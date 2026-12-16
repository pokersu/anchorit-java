package com.ancorit.core;

import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.SeqSmith;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Pure-Java 后端的「定位」能力，1:1 对齐 anchorit-rs 的 FFI 层
 * {@code ffi.rs}（{@code ancorit_locate} / {@code ancorit_locate_with_coverage} /
 * {@code ancorit_locate_many}）。
 *
 * <p>输入输出与 FFI 完全一致：units JSON（{@code [{"text","kind","source_index",
 * ...kind-specific fields}]}）+ context/value，返回匹配的 location JSON 数组。
 * 有了本类，Java 侧就可以在「调用 Rust FFI」之外，拥有一个不依赖 native 库的
 * 纯 Java 路径，两者结果应逐字段一致。
 *
 * <p>核心逻辑逐行对应 Rust {@code locate.rs}：
 * <ul>
 *   <li>{@code normalize_seq} → {@link #normalizeCps}
 *   <li>{@code normalize_unit_with_map} → {@link #normalizeUnit}
 *   <li>{@code prepare_units} → {@link #prepareUnits}
 *   <li>{@code locate_with_coverage} → {@link #locateOne}（context 局部对齐 + value 精确定位）
 *   <li>{@code estimate_bbox} → {@link #estimateBbox}（字符比例子块）
 * </ul>
 */
public final class Locator {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** Rust {@code locate::DEFAULT_VALUE_COVERAGE}。 */
  public static final double DEFAULT_VALUE_COVERAGE = 0.5;

  private static final int GAP_OPEN = -2;
  private static final int GAP_EXTEND = -2;

  private Locator() {}

  // ---------------------------------------------------------------------
  // 归一化（对应 Rust normalize_seq / normalize_unit_with_map / folds_to_space）
  // ---------------------------------------------------------------------

  /** Rust 的 {@code normalize_seq}：strict 后 trim，取码点序列。 */
  private static int[] normalizeCps(String text) {
    return TextNormalizer.trim(TextNormalizer.strict(text)).codepoints();
  }

  /**
   * Rust 的 {@code normalize_unit_with_map}：strict 后不 trim；若原文首字符会
   * 折叠成空格，则补一个前导空格（映射到源偏移 0），并保留码点→源 UTF-16 索引映射。
   */
  private static NormalizedText normalizeUnit(String text) {
    NormalizedText nt = TextNormalizer.strict(text);
    int[] cps = nt.codepoints();
    int[] map = nt.sourceMap();
    boolean leadingFold = !text.isEmpty() && TextNormalizer.foldsToSpace(text.codePointAt(0));
    if (leadingFold) {
      int[] v = new int[cps.length + 1];
      v[0] = ' ';
      System.arraycopy(cps, 0, v, 1, cps.length);
      int[] vm = new int[map.length + 1];
      vm[0] = 0;
      System.arraycopy(map, 0, vm, 1, map.length);
      return new NormalizedText(v, vm, nt.alphabet());
    }
    return nt;
  }

  // ---------------------------------------------------------------------
  // units 准备（对应 Rust prepare_units）
  // ---------------------------------------------------------------------

  private record NormUnit(TextUnit unit, int[] cps, int[] sourceMap, int fullStart, int fullEnd) {}

  private record Prepared(List<NormUnit> units, int[] full) {}

  private static Prepared prepareUnits(List<TextUnit> units) {
    List<TextUnit> sorted = new ArrayList<>(units);
    sorted.sort(Comparator.comparingInt(TextUnit::sourceIndex));

    List<Integer> fullList = new ArrayList<>();
    List<NormUnit> normUnits = new ArrayList<>();
    for (TextUnit u : sorted) {
      NormalizedText nt = normalizeUnit(u.text());
      int[] cps = nt.codepoints();
      int[] map = nt.sourceMap();
      if (cps.length == 0) {
        normUnits.add(new NormUnit(u, cps, map, fullList.size(), fullList.size()));
        continue;
      }
      int start = fullList.size();
      for (int cp : cps) {
        fullList.add(cp);
      }
      int end = fullList.size();
      normUnits.add(new NormUnit(u, cps, map, start, end));
    }
    // 末尾悬挂空格直接丢弃（对应 Rust 的 while full.last() == ' ' { pop }）。
    while (!fullList.isEmpty() && fullList.get(fullList.size() - 1) == ' ') {
      fullList.remove(fullList.size() - 1);
    }
    int[] full = new int[fullList.size()];
    for (int i = 0; i < full.length; i++) {
      full[i] = fullList.get(i);
    }
    return new Prepared(normUnits, full);
  }

  // ---------------------------------------------------------------------
  // 结果封装（对应 Rust LocatedUnit）
  // ---------------------------------------------------------------------

  private record LocatedUnit(
      Location location, int sourceIndex, int score, double coverage, String text) {

    LocatedUnit withLocation(Location newLocation) {
      return new LocatedUnit(newLocation, sourceIndex, score, coverage, text);
    }

    ObjectNode toJson(ObjectMapper m) {
      ObjectNode n = m.createObjectNode();
      n.put("source_index", sourceIndex);
      n.put("score", score);
      n.put("coverage", coverage);
      n.put("text", text);
      n.put("kind", location.kind());
      if (location instanceof TimeLocation t) {
        n.put("start_ms", t.startMs());
        n.put("end_ms", t.endMs());
      } else if (location instanceof BBoxLocation b) {
        n.put("top", b.top());
        n.put("left", b.left());
        n.put("bottom", b.bottom());
        n.put("right", b.right());
      } else if (location instanceof CellLocation c) {
        n.put("sheet", c.sheet());
        n.put("row", c.row());
        n.put("col", c.col());
        n.put("end_row", c.endRow());
        n.put("end_col", c.endCol());
      } else if (location instanceof SelectorLocation s) {
        n.put("selector", s.selector());
      } else if (location instanceof OffsetLocation o) {
        n.put("offset_start", o.start());
        n.put("offset_end", o.end());
      }
      return n;
    }
  }

  // ---------------------------------------------------------------------
  // 定位核心（对应 Rust locate_with_coverage）
  // ---------------------------------------------------------------------

  private static boolean isAsciiOnly(int[] cps) {
    for (int cp : cps) {
      if (cp > 0x7F) {
        return false;
      }
    }
    return true;
  }

  private static byte[] encodeAscii(int[] cps) {
    byte[] out = new byte[cps.length];
    for (int i = 0; i < cps.length; i++) {
      int idx = TextNormalizer.ALIGN_ALPHABET_STRICT.indexOf((char) cps[i]);
      if (idx < 0) {
        throw new IllegalArgumentException("code point not in ASCII alphabet");
      }
      out[i] = (byte) idx;
    }
    return out;
  }

  /** Rust {@code local_align_auto}：双路 ASCII/Unicode 分派。 */
  private static Alignment localAlignAuto(int[] a, int[] b) {
    if (isAsciiOnly(a) && isAsciiOnly(b)) {
      return SeqSmith.localAlign(
          encodeAscii(a), encodeAscii(b), TextNormalizer.SCORE_MATRIX_STRICT, GAP_OPEN, GAP_EXTEND);
    }
    return SeqSmith.localAlignUnicode(a, b, GAP_OPEN, GAP_EXTEND);
  }

  /** Rust {@code f64::round}（ties away from zero）语义。 */
  private static double rustRound(double x) {
    if (Double.isNaN(x) || Double.isInfinite(x)) {
      return x;
    }
    if (x >= 0) {
      double f = Math.floor(x);
      return (x - f >= 0.5) ? f + 1.0 : f;
    }
    double c = Math.ceil(x);
    return (c - x >= 0.5) ? c - 1.0 : c;
  }

  private static int rustRoundToInt(double x) {
    return (int) rustRound(x);
  }

  private static double roundCoverage(double v) {
    return rustRound(v * 1000.0) / 1000.0;
  }

  private static List<LocatedUnit> locateOne(
      Prepared prepared, String context, String value, boolean precise, double valueCoverage) {
    int[] q = normalizeCps(context);
    int[] v = normalizeCps(value);
    if (q.length == 0 || prepared.full.length == 0) {
      return List.of();
    }

    Alignment aln = localAlignAuto(prepared.full, q);
    if (aln.score() <= 0) {
      return List.of();
    }
    int start = aln.aStart();
    int end = aln.aEnd();
    double ctxCoverage = roundCoverage(aln.score() / (double) Math.max(q.length, 1));

    if (precise && v.length > 0) {
      int[] ctxSlice = Arrays.copyOfRange(prepared.full, start, end);
      if (ctxSlice.length > 0) {
        Alignment valAln = localAlignAuto(ctxSlice, v);
        double valCoverage = valAln.score() / (double) Math.max(v.length, 1);
        if (valCoverage >= valueCoverage) {
          int vStart = start + valAln.aStart();
          int vEnd = start + valAln.aEnd();
          double cov = roundCoverage(valCoverage);

          List<LocatedUnit> result = new ArrayList<>();
          for (NormUnit nu : prepared.units) {
            if (nu.cps.length == 0 || nu.fullStart >= nu.fullEnd) {
              continue;
            }
            if (nu.fullStart < vEnd && nu.fullEnd > vStart) {
              Location location = nu.unit.location();
              // Offset 值级细化（对应 Rust 的 Location::Offset 分支）。
              if (location instanceof OffsetLocation) {
                int cs = Math.max(vStart, nu.fullStart) - nu.fullStart;
                int ce = Math.min(vEnd, nu.fullEnd) - nu.fullStart;
                if (cs < ce) {
                  int bs = nu.sourceMap[cs];
                  int be = nu.sourceMap[ce];
                  location =
                      new OffsetLocation(
                          nu.unit.text().codePointCount(0, bs),
                          nu.unit.text().codePointCount(0, be));
                }
              }
              result.add(
                  new LocatedUnit(
                      location, nu.unit.sourceIndex(), valAln.score(), cov, nu.unit.text()));
            }
          }

          // 单 unit 时按字符比例细化 bbox（对应 Rust estimate_bbox 分支）。
          if (result.size() == 1) {
            for (NormUnit nu : prepared.units) {
              if (nu.cps.length > 0 && nu.fullStart < vEnd && nu.fullEnd > vStart) {
                Alignment unitAln = localAlignAuto(nu.cps, v);
                BBoxLocation box = estimateBbox(nu.unit.location(), nu.cps.length, unitAln);
                if (box != null) {
                  result.set(0, result.get(0).withLocation(box));
                }
                break;
              }
            }
          }

          if (!result.isEmpty()) {
            return result;
          }
        }
      }
    }

    // block-level：返回 context 覆盖的所有 unit。
    List<LocatedUnit> result = new ArrayList<>();
    for (NormUnit nu : prepared.units) {
      if (nu.cps.length == 0 || nu.fullStart >= nu.fullEnd) {
        continue;
      }
      if (nu.fullStart < end && nu.fullEnd > start) {
        result.add(
            new LocatedUnit(
                nu.unit.location(), nu.unit.sourceIndex(), aln.score(), ctxCoverage, nu.unit.text()));
      }
    }
    return result;
  }

  /** Rust 的 {@code estimate_bbox}：字符比例子块估计（仅 bbox 后端）。 */
  private static BBoxLocation estimateBbox(Location location, int total, Alignment aln) {
    if (!(location instanceof BBoxLocation b)) {
      return null;
    }
    double t = Math.max(total, 1);
    double s = aln.aStart() / t;
    double e = aln.aEnd() / t;
    double width = b.right() - b.left();
    double vl = b.left() + s * width;
    double vr = b.left() + e * width;
    return new BBoxLocation(
        b.top(), rustRoundToInt(vl), b.bottom(), rustRoundToInt(vr));
  }

  // ---------------------------------------------------------------------
  // units JSON 解析（对应 Rust FfiUnit / serde flatten Location）
  // ---------------------------------------------------------------------

  /** 解析 FFI wire JSON 的 units 数组为 {@link TextUnit} 列表（字段缺失或类型错误即抛错）。 */
  public static List<TextUnit> parseUnits(String unitsJson) {
    try {
      JsonNode arr = MAPPER.readTree(unitsJson);
      if (arr == null || !arr.isArray()) {
        throw new IllegalArgumentException("units JSON must be an array");
      }
      List<TextUnit> units = new ArrayList<>();
      for (JsonNode node : arr) {
        units.add(parseUnit(node));
      }
      return units;
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalArgumentException("bad units JSON", e);
    }
  }

  private static TextUnit parseUnit(JsonNode node) {
    if (node == null || !node.isObject()) {
      throw new IllegalArgumentException("unit must be a JSON object");
    }
    String text = requireString(node, "text");
    int sourceIndex = requireInt(node, "source_index");
    String kind = requireString(node, "kind");
    Location location =
        switch (kind) {
          case "time" -> new TimeLocation(
              requireLong(node, "start_ms"), requireLong(node, "end_ms"));
          case "bbox" -> new BBoxLocation(
              requireInt(node, "top"),
              requireInt(node, "left"),
              requireInt(node, "bottom"),
              requireInt(node, "right"));
          case "cell" -> new CellLocation(
              requireString(node, "sheet"),
              requireInt(node, "row"),
              requireInt(node, "col"),
              requireInt(node, "end_row"),
              requireInt(node, "end_col"));
          case "selector" -> new SelectorLocation(requireString(node, "selector"));
          case "offset" -> new OffsetLocation(
              requireUsizeAsInt(node, "offset_start"),
              requireUsizeAsInt(node, "offset_end"));
          default -> throw new IllegalArgumentException("unknown unit kind: " + kind);
        };
    return new TextUnit(text, location, sourceIndex);
  }

  private static JsonNode requireField(JsonNode node, String name) {
    JsonNode v = node.get(name);
    if (v == null || v.isNull()) {
      throw new IllegalArgumentException("unit is missing field `" + name + "`");
    }
    return v;
  }

  private static String requireString(JsonNode node, String name) {
    JsonNode v = requireField(node, name);
    if (!v.isTextual()) {
      throw new IllegalArgumentException("field `" + name + "` must be a string");
    }
    return v.asText();
  }

  private static long requireLong(JsonNode node, String name) {
    JsonNode v = requireField(node, name);
    if (!v.isIntegralNumber() || !v.canConvertToLong()) {
      throw new IllegalArgumentException("field `" + name + "` must be an i64");
    }
    return v.longValue();
  }

  private static int requireInt(JsonNode node, String name) {
    JsonNode v = requireField(node, name);
    if (!v.isIntegralNumber() || !v.canConvertToInt()) {
      throw new IllegalArgumentException("field `" + name + "` must be an i32");
    }
    return v.intValue();
  }

  private static int requireUsizeAsInt(JsonNode node, String name) {
    long v = requireLong(node, name);
    if (v < 0 || v > Integer.MAX_VALUE) {
      throw new IllegalArgumentException("field `" + name + "` out of range");
    }
    return (int) v;
  }

  // ---------------------------------------------------------------------
  // 公开 API（对应 ancorit_locate / ancorit_locate_with_coverage / ancorit_locate_many）
  // ---------------------------------------------------------------------

  /** 定位一个 context/value（默认 value 覆盖率阈值 0.5），返回与 FFI 相同的 JSON 数组。 */
  public static String locate(String unitsJson, String context, String value, boolean precise) {
    return locate(unitsJson, context, value, precise, DEFAULT_VALUE_COVERAGE);
  }

  /**
   * 定位一个 context/value，并显式指定 value 覆盖率阈值（对应 Rust
   * {@code ancorit_locate_with_coverage}）。
   */
  public static String locate(
      String unitsJson, String context, String value, boolean precise, double valueCoverage) {
    List<TextUnit> units = parseUnits(unitsJson);
    Prepared prepared = prepareUnits(units);
    List<LocatedUnit> matches = locateOne(prepared, context, value, precise, valueCoverage);
    ArrayNode out = MAPPER.createArrayNode();
    for (LocatedUnit m : matches) {
      out.add(m.toJson(MAPPER));
    }
    return out.toString();
  }

  private record Query(String context, String value, boolean precise, double valueCoverage) {}

  private record QueryResult(String context, String value, List<LocatedUnit> matches) {}

  /** 批量定位，返回与 FFI 相同的 {@code [{"context","value","matches":[...]}]}。 */
  public static String locateMany(String unitsJson, String queriesJson) {
    List<TextUnit> units = parseUnits(unitsJson);
    Prepared prepared = prepareUnits(units);
    List<Query> queries = parseQueries(queriesJson);

    // 并行计算每个 query 的 matches：locateOne 对 prepared 只读，线程安全；
    // collect 到 List 保持遇到顺序，所以结果与输入 queries 一一对应。
    List<QueryResult> results =
        IntStream.range(0, queries.size())
            .parallel()
            .mapToObj(
                i -> {
                  Query q = queries.get(i);
                  return new QueryResult(
                      q.context(),
                      q.value(),
                      locateOne(prepared, q.context(), q.value(), q.precise(), q.valueCoverage()));
                })
            .collect(Collectors.toList());

    ArrayNode out = MAPPER.createArrayNode();
    for (QueryResult r : results) {
      ObjectNode item = out.addObject();
      item.put("context", r.context());
      item.put("value", r.value());
      ArrayNode matchesArr = item.putArray("matches");
      for (LocatedUnit m : r.matches()) {
        matchesArr.add(m.toJson(MAPPER));
      }
    }
    return out.toString();
  }

  private static List<Query> parseQueries(String queriesJson) {
    try {
      JsonNode arr = MAPPER.readTree(queriesJson);
      if (arr == null || !arr.isArray()) {
        throw new IllegalArgumentException("queries JSON must be an array");
      }
      List<Query> out = new ArrayList<>();
      for (JsonNode node : arr) {
        if (node == null || !node.isObject()) {
          throw new IllegalArgumentException("query must be a JSON object");
        }
        String context = requireString(node, "context");
        String value = "";
        if (node.has("value")) {
          JsonNode vn = node.get("value");
          if (!vn.isTextual()) {
            throw new IllegalArgumentException("field `value` must be a string");
          }
          value = vn.asText();
        }
        boolean precise = false;
        if (node.has("precise")) {
          JsonNode pn = node.get("precise");
          if (!pn.isBoolean()) {
            throw new IllegalArgumentException("field `precise` must be a boolean");
          }
          precise = pn.asBoolean();
        }
        double valueCoverage = DEFAULT_VALUE_COVERAGE;
        if (node.has("value_coverage")) {
          JsonNode cn = node.get("value_coverage");
          if (!cn.isNumber()) {
            throw new IllegalArgumentException("field `value_coverage` must be a number");
          }
          valueCoverage = cn.asDouble();
        }
        out.add(new Query(context, value, precise, valueCoverage));
      }
      return out;
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalArgumentException("bad queries JSON", e);
    }
  }
}
