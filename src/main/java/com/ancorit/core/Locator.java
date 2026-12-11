package com.ancorit.core;

import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.SeqSmith;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Pure-Java 后端的「定位」能力，1:1 对齐 anchorit-rs 的 FFI 层
 * {@code ffi.rs}（{@code ancorit_locate} / {@code ancorit_locate_many}）。
 *
 * <p>输入输出与 FFI 完全一致：units JSON（{@code [{"text","kind","source_index",
 * ...kind-specific fields}]}）+ context/value，返回匹配的 location JSON 数组。
 * 有了本类，Java 侧就可以在「调用 Rust FFI」之外，拥有一个不依赖 native 库的
 * 纯 Java 路径，两者结果应逐字段一致。
 *
 * <p>核心逻辑逐行对应 Rust：
 * <ul>
 *   <li>{@code normalize_cps} → {@link #normalizeCps}
 *   <li>{@code normalize_unit} → {@link #normalizeUnit}（含前导可折叠字符折空格）
 *   <li>{@code prepare_units} → {@link #prepareUnits}
 *   <li>{@code locate_one} → {@link #locateOne}（context 局部对齐 + value 精确定位）
 *   <li>{@code estimate_bbox} → {@link #estimateBbox}（字符比例子块）
 * </ul>
 */
public final class Locator {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** Rust 侧 {@code VALUE_COVERAGE_THRESHOLD}。 */
  private static final double VALUE_COVERAGE_THRESHOLD = 0.8;

  private Locator() {}

  // ---------------------------------------------------------------------
  // 归一化（对应 Rust normalize_cps / normalize_unit / folds_to_space）
  // ---------------------------------------------------------------------

  /** Rust 的 {@code folds_to_space}：NFKD 分解后既非字母数字也非组合标记。 */
  private static boolean foldsToSpace(int cp) {
    String decomposed =
        java.text.Normalizer.normalize(
            new String(Character.toChars(cp)), java.text.Normalizer.Form.NFKD);
    for (int k = 0; k < decomposed.length(); ) {
      int d = decomposed.codePointAt(k);
      k += Character.charCount(d);
      if (Character.isLetterOrDigit(d) || isCombiningMark(d)) {
        return false;
      }
    }
    return true;
  }

  private static boolean isCombiningMark(int cp) {
    int type = Character.getType(cp);
    return type == Character.NON_SPACING_MARK
        || type == Character.COMBINING_SPACING_MARK
        || type == Character.ENCLOSING_MARK;
  }

  /** Rust 的 {@code normalize_cps}：strict 后 trim，取码点序列。 */
  private static int[] normalizeCps(String text) {
    return TextNormalizer.trim(TextNormalizer.strict(text)).codepoints();
  }

  /**
   * Rust 的 {@code normalize_unit}：strict 后，若原文首字符会折叠成空格，
   * 则补一个前导空格，保持 word 级 unit 与 context 内部相同标点一致。
   */
  private static int[] normalizeUnit(String text) {
    int[] cps = TextNormalizer.strict(text).codepoints();
    boolean leadingFold = !text.isEmpty() && foldsToSpace(text.codePointAt(0));
    if (leadingFold) {
      int[] v = new int[cps.length + 1];
      v[0] = ' ';
      System.arraycopy(cps, 0, v, 1, cps.length);
      return v;
    }
    return cps;
  }

  // ---------------------------------------------------------------------
  // units 准备（对应 Rust prepare_units）
  // ---------------------------------------------------------------------

  private record NormUnit(TextUnit unit, int[] cps, int fullStart, int fullEnd) {}

  private record Prepared(List<NormUnit> units, int[] full) {}

  private static Prepared prepareUnits(List<TextUnit> units) {
    List<TextUnit> sorted = new ArrayList<>(units);
    sorted.sort(Comparator.comparingInt(TextUnit::sourceIndex));

    List<Integer> fullList = new ArrayList<>();
    List<NormUnit> normUnits = new ArrayList<>();
    for (TextUnit u : sorted) {
      int[] cps = normalizeUnit(u.text());
      if (cps.length == 0) {
        normUnits.add(new NormUnit(u, cps, fullList.size(), fullList.size()));
        continue;
      }
      int start = fullList.size();
      for (int cp : cps) {
        fullList.add(cp);
      }
      int end = fullList.size();
      normUnits.add(new NormUnit(u, cps, start, end));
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
      n.put("kind", location.kind());
      n.put("source_index", sourceIndex);
      n.put("score", score);
      n.put("coverage", coverage);
      n.put("text", text);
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
  // 定位核心（对应 Rust locate_one）
  // ---------------------------------------------------------------------

  private static List<LocatedUnit> locateOne(
      Prepared prepared, String context, String value, boolean precise) {
    int[] q = normalizeCps(context);
    int[] v = normalizeCps(value);
    if (q.length == 0 || prepared.full.length == 0) {
      return List.of();
    }

    Alignment aln = SeqSmith.localAlignUnicode(prepared.full, q, -2, -2);
    if (aln.score() <= 0) {
      return List.of();
    }
    int start = aln.aStart();
    int end = aln.aEnd();
    double ctxCoverage =
        Math.round(aln.score() / (double) Math.max(q.length, 1) * 1000.0) / 1000.0;

    if (precise && v.length > 0) {
      int[] ctxSlice = java.util.Arrays.copyOfRange(prepared.full, start, end);
      if (ctxSlice.length > 0) {
        Alignment valAln = SeqSmith.localAlignUnicode(ctxSlice, v, -2, -2);
        double valCoverage = valAln.score() / (double) Math.max(v.length, 1);
        if (valCoverage >= VALUE_COVERAGE_THRESHOLD) {
          int vStart = start + valAln.aStart();
          int vEnd = start + valAln.aEnd();
          double cov = Math.round(valCoverage * 1000.0) / 1000.0;

          List<LocatedUnit> result = new ArrayList<>();
          for (NormUnit nu : prepared.units) {
            if (nu.cps.length == 0 || nu.fullStart >= nu.fullEnd) {
              continue;
            }
            if (nu.fullStart < vEnd && nu.fullEnd > vStart) {
              result.add(
                  new LocatedUnit(
                      nu.unit.location(), nu.unit.sourceIndex(), valAln.score(), cov, nu.unit.text()));
            }
          }

          // 单 unit 时按字符比例细化 bbox（对应 Rust estimate_bbox 分支）。
          if (result.size() == 1) {
            for (NormUnit nu : prepared.units) {
              if (nu.cps.length > 0 && nu.fullStart < vEnd && nu.fullEnd > vStart) {
                Alignment unitAln = SeqSmith.localAlignUnicode(nu.cps, v, -2, -2);
                int[] box = estimateBbox(nu.unit.location(), nu.cps.length, unitAln);
                if (box != null) {
                  result.set(
                      0,
                      result.get(0).withLocation(new BBoxLocation(box[0], box[1], box[2], box[3])));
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
  private static int[] estimateBbox(Location location, int total, Alignment aln) {
    if (!(location instanceof BBoxLocation b)) {
      return null;
    }
    double t = Math.max(total, 1);
    double s = aln.aStart() / t;
    double e = aln.aEnd() / t;
    double width = b.right() - b.left();
    double vl = b.left() + s * width;
    double vr = b.left() + e * width;
    return new int[] {b.top(), (int) Math.round(vl), b.bottom(), (int) Math.round(vr)};
  }

  // ---------------------------------------------------------------------
  // units JSON 解析（对应 Rust FfiUnit）
  // ---------------------------------------------------------------------

  private static List<TextUnit> parseUnits(String unitsJson) {
    try {
      JsonNode arr = MAPPER.readTree(unitsJson);
      List<TextUnit> units = new ArrayList<>();
      for (JsonNode node : arr) {
        units.add(parseUnit(node));
      }
      return units;
    } catch (Exception e) {
      throw new IllegalArgumentException("bad units JSON", e);
    }
  }

  private static TextUnit parseUnit(JsonNode node) {
    String kind = node.path("kind").asText("");
    String text = node.path("text").asText("");
    int sourceIndex = node.path("source_index").asInt(-1);
    Location location =
        switch (kind) {
          case "time" -> new TimeLocation(
              node.path("start_ms").asLong(0), node.path("end_ms").asLong(0));
          case "bbox" -> new BBoxLocation(
              node.path("top").asInt(0),
              node.path("left").asInt(0),
              node.path("bottom").asInt(0),
              node.path("right").asInt(0));
          case "cell" -> new CellLocation(
              node.path("sheet").asText(""),
              node.path("row").asInt(0),
              node.path("col").asInt(0),
              node.path("end_row").asInt(0),
              node.path("end_col").asInt(0));
          case "selector" -> new SelectorLocation(node.path("selector").asText(""));
          case "offset" -> new OffsetLocation(
              node.path("offset_start").asInt(0), node.path("offset_end").asInt(0));
          default -> throw new IllegalArgumentException("unknown unit kind: " + kind);
        };
    return new TextUnit(text, location, sourceIndex);
  }

  // ---------------------------------------------------------------------
  // 公开 API（对应 ancorit_locate / ancorit_locate_many）
  // ---------------------------------------------------------------------

  /**
   * 定位一个 context/value（词级 precise 或块级），返回与 FFI 相同的 JSON 数组。
   */
  public static String locate(String unitsJson, String context, String value, boolean precise) {
    List<TextUnit> units = parseUnits(unitsJson);
    Prepared prepared = prepareUnits(units);
    List<LocatedUnit> matches = locateOne(prepared, context, value, precise);
    ArrayNode out = MAPPER.createArrayNode();
    for (LocatedUnit m : matches) {
      out.add(m.toJson(MAPPER));
    }
    return out.toString();
  }

  private record QueryResult(String context, String value, List<LocatedUnit> matches) {}

  /** 批量定位，返回与 FFI 相同的 {@code [{"context","value","matches":[...]}]}。 */
  public static String locateMany(String unitsJson, String queriesJson) {
    List<TextUnit> units = parseUnits(unitsJson);
    Prepared prepared = prepareUnits(units);
    try {
      JsonNode queries = MAPPER.readTree(queriesJson);
      int n = queries.size();

      // 并行计算每个 query 的 matches：locateOne 对 prepared 只读，线程安全；
      // collect 到 List 保持遇到顺序，所以结果与输入 queries 一一对应。
      List<QueryResult> results =
          IntStream.range(0, n)
              .parallel()
              .mapToObj(
                  i -> {
                    JsonNode q = queries.get(i);
                    String context = q.path("context").asText("");
                    String value = q.path("value").asText("");
                    boolean precise = q.path("precise").asBoolean(false);
                    return new QueryResult(
                        context, value, locateOne(prepared, context, value, precise));
                  })
              .collect(Collectors.toList());

      ArrayNode out = MAPPER.createArrayNode();
      for (QueryResult r : results) {
        ObjectNode item = out.addObject();
        item.put("context", r.context);
        item.put("value", r.value);
        ArrayNode matchesArr = item.putArray("matches");
        for (LocatedUnit m : r.matches) {
          matchesArr.add(m.toJson(MAPPER));
        }
      }
      return out.toString();
    } catch (Exception e) {
      throw new IllegalArgumentException("bad queries JSON", e);
    }
  }
}
