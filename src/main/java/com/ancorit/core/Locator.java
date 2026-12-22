package com.ancorit.core;

import com.ancorit.core.alignment.Alignment;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Locate core — the 1:1 port of Rust {@code locate.rs}. Exposes the same
 * {@link Prepared} / {@link Match} pipeline ({@link #prepareUnits},
 * {@link #locate(Prepared, String, String, boolean)},
 * {@link #locateWithCoverage(Prepared, String, String, boolean, double)}), with
 * JSON wire helpers mirroring {@code ffi.rs}.
 */
public final class Locator {

  /** Rust {@code locate::DEFAULT_VALUE_COVERAGE}. */
  public static final double DEFAULT_VALUE_COVERAGE = 0.5;

  private static final int GAP_OPEN = -2;
  private static final int GAP_EXTEND = -2;

  private static final ObjectMapper MAPPER =
      new ObjectMapper()
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

  private Locator() {}

  /** One hit: refined location + locating metadata (Rust {@code locate::Match}). */
  public record Match(
      Location location, int sourceIndex, String text, int score, double coverage) {}

  private record NormUnit(
      TextUnit unit, Seq seq, long[] sourceMap, int fullStart, int fullEnd) {}

  /** Pre-normalized units + concatenated full sequence, reusable across queries. */
  public static final class Prepared {
    private final List<NormUnit> units;
    private final Seq full;

    private Prepared(List<NormUnit> units, Seq full) {
      this.units = units;
      this.full = full;
    }
  }

  private record NormalizedUnit(int[] cps, long[] sourceMap) {}

  // ---------------------------------------------------------------------
  // Normalization
  // ---------------------------------------------------------------------

  /** Rust {@code normalize_seq}: strict + trim, then as a pre-encoded sequence. */
  private static Seq normalizeSeq(String text) {
    NormalizedText nt = TextNormalizer.trim(TextNormalizer.strict(text));
    return Seq.fromChars(nt.codepoints());
  }

  /**
   * Rust {@code normalize_unit_with_map}: strict without trim; if the source
   * starts with a char that folds to a space, prepend a synthetic leading space
   * mapped to byte offset 0.
   */
  private static NormalizedUnit normalizeUnitWithMap(String text) {
    NormalizedText nt = TextNormalizer.strict(text);
    int[] cps = nt.codepoints();
    long[] map = nt.sourceMap();
    boolean leadingFold = !text.isEmpty() && TextNormalizer.foldsToSpace(text.codePointAt(0));
    if (leadingFold) {
      int[] v = new int[cps.length + 1];
      v[0] = ' ';
      System.arraycopy(cps, 0, v, 1, cps.length);
      long[] vm = new long[map.length + 1];
      vm[0] = 0L;
      System.arraycopy(map, 0, vm, 1, map.length);
      return new NormalizedUnit(v, vm);
    }
    return new NormalizedUnit(cps, map);
  }

  // ---------------------------------------------------------------------
  // Prepared units (Rust prepare_units)
  // ---------------------------------------------------------------------

  public static Prepared prepareUnits(List<TextUnit> units) {
    List<TextUnit> sorted = new ArrayList<>(units);
    sorted.sort(Comparator.comparingInt(TextUnit::sourceIndex));

    List<Integer> fullList = new ArrayList<>();
    List<NormUnit> normUnits = new ArrayList<>();
    for (TextUnit u : sorted) {
      NormalizedUnit normalized = normalizeUnitWithMap(u.text());
      int[] cps = normalized.cps();
      long[] map = normalized.sourceMap();
      if (cps.length == 0) {
        normUnits.add(
            new NormUnit(u, Seq.fromCps(new int[0]), map, fullList.size(), fullList.size()));
        continue;
      }
      int start = fullList.size();
      for (int cp : cps) {
        fullList.add(cp);
      }
      int end = fullList.size();
      normUnits.add(new NormUnit(u, Seq.fromCps(cps), map, start, end));
    }
    // A trailing space on the last unit is a dangling separator; drop it.
    while (!fullList.isEmpty() && fullList.get(fullList.size() - 1) == ' ') {
      fullList.remove(fullList.size() - 1);
    }
    int[] full = new int[fullList.size()];
    for (int i = 0; i < full.length; i++) {
      full[i] = fullList.get(i);
    }
    return new Prepared(normUnits, Seq.fromCps(full));
  }

  // ---------------------------------------------------------------------
  // Locate core (Rust locate_with_coverage)
  // ---------------------------------------------------------------------

  private static double roundCoverage(double v) {
    return TextNormalizer.rustRound(v * 1000.0) / 1000.0;
  }

  /** Character-proportional sub-block estimate (bbox locations only). */
  private static BBoxLocation estimateBbox(Location location, int total, Alignment aln) {
    if (!(location instanceof BBoxLocation b)) {
      return null;
    }
    double t = Math.max(total, 1);
    double s = aln.aStart() / t;
    double e = aln.aEnd() / t;
    double width = (double) b.right() - b.left();
    double vl = b.left() + s * width;
    double vr = b.left() + e * width;
    return new BBoxLocation(
        b.top(),
        TextNormalizer.rustRoundToInt(vl),
        b.bottom(),
        TextNormalizer.rustRoundToInt(vr));
  }

  /** Rust {@code locate}: locate one context/value with default value coverage. */
  public static List<Match> locate(
      Prepared prepared, String context, String value, boolean precise) {
    return locate(prepared, context, value, precise, true);
  }

  /**
   * Rust {@code locate} with an explicit {@code fallback_to_context}: when the
   * value is uncertain (below threshold / no hit), {@code true} falls back to
   * the block-level context result; {@code false} returns an empty list.
   */
  public static List<Match> locate(
      Prepared prepared,
      String context,
      String value,
      boolean precise,
      boolean fallbackToContext) {
    return locateWithCoverage(
        prepared, context, value, precise, DEFAULT_VALUE_COVERAGE, fallbackToContext);
  }

  /** Rust {@code locate_with_coverage}. */
  public static List<Match> locateWithCoverage(
      Prepared prepared,
      String context,
      String value,
      boolean precise,
      double valueCoverage) {
    return locateWithCoverage(prepared, context, value, precise, valueCoverage, true);
  }

  /** Rust {@code locate_with_coverage} with an explicit {@code fallback_to_context}. */
  public static List<Match> locateWithCoverage(
      Prepared prepared,
      String context,
      String value,
      boolean precise,
      double valueCoverage,
      boolean fallbackToContext) {
    Seq q = normalizeSeq(context);
    Seq v = normalizeSeq(value);
    if (q.isEmpty() || prepared.full.isEmpty()) {
      return List.of();
    }

    Alignment aln = Seq.localAlign(prepared.full, q, false, GAP_OPEN, GAP_EXTEND);
    if (aln.score() <= 0) {
      return List.of();
    }
    int start = aln.aStart();
    int end = aln.aEnd();
    double ctxCoverage = roundCoverage(aln.score() / (double) Math.max(q.len(), 1));

    if (precise && !v.isEmpty()) {
      List<Match> valueMatches = locateValue(prepared, start, end, value, v, valueCoverage);
      if (valueMatches != null) {
        return valueMatches;
      }
      // value 未达覆盖率阈值 / 无命中。
      if (!fallbackToContext) {
        return List.of();
      }
      // fallback_to_context=true：退化为块级。
    }

    return buildBlockMatches(prepared, start, end, aln.score(), ctxCoverage);
  }

  /** Rust {@code locate_value}: 在 context 覆盖区间内定位 value，未命中返回 null。 */
  private static List<Match> locateValue(
      Prepared prepared,
      int start,
      int end,
      String value,
      Seq v,
      double valueCoverage) {
    Seq ctxSlice = prepared.full.slice(start, end);
    if (ctxSlice.isEmpty()) {
      return null;
    }
    Alignment valAln = Seq.localAlign(ctxSlice, v, false, GAP_OPEN, GAP_EXTEND);
    double valCoverage = valAln.score() / (double) Math.max(v.len(), 1);
    if (valCoverage < valueCoverage) {
      return null;
    }

    // 第 1 层：原文完整相等（唯一命中才算精确）。
    List<Match> raw = rawExactUnits(prepared, start, end, value);
    if (raw.size() == 1) {
      return raw;
    }
    if (raw.size() > 1) {
      return null; // 歧义：value 在 context 内多次独立出现，交给 fallback。
    }

    // 第 2 层：归一化完整匹配（唯一命中才算精确）。
    List<Match> exact = exactValueUnits(prepared, start, end, value, v);
    if (exact.size() == 1) {
      return exact;
    }
    if (exact.size() > 1) {
      return null; // 歧义。
    }

    int vStart = start + valAln.aStart();
    int vEnd = start + valAln.aEnd();
    double cov = roundCoverage(valCoverage);
    List<Match> matches = buildValueMatches(prepared, vStart, vEnd, v, valAln.score(), cov);
    return matches.isEmpty() ? null : matches;
  }

  /** Rust {@code overlapping_units}: 与 full 区间重叠的非空 unit。 */
  private static List<NormUnit> overlappingUnits(Prepared prepared, int start, int end) {
    List<NormUnit> out = new ArrayList<>();
    for (NormUnit nu : prepared.units) {
      if (!nu.seq.isEmpty() && nu.fullStart < end && nu.fullEnd > start) {
        out.add(nu);
      }
    }
    return out;
  }

  /** Rust {@code raw_exact_units}: 原文完整相等（trim 两端空白 + ASCII lowercase，保留标点）。 */
  private static List<Match> rawExactUnits(
      Prepared prepared, int start, int end, String value) {
    String target = asciiLower(value.trim());
    if (target.isEmpty()) {
      return List.of();
    }
    List<Match> result = new ArrayList<>();
    for (NormUnit nu : overlappingUnits(prepared, start, end)) {
      String text = nu.unit.text();
      String trimmed = text.trim();
      if (!asciiLower(trimmed).equals(target)) {
        continue;
      }
      // value 在 unit 原文中的 code point 区间（剥离两端空白）。
      int lead = text.indexOf(trimmed);
      int leadChars = text.codePointCount(0, lead);
      int valChars = trimmed.codePointCount(0, trimmed.length());

      Location location = nu.unit.location();
      if (location instanceof OffsetLocation) {
        location = new OffsetLocation(leadChars, (long) leadChars + valChars);
      } else if (location instanceof BBoxLocation b) {
        double total = Math.max(text.codePointCount(0, text.length()), 1);
        double s = leadChars / total;
        double e = (leadChars + valChars) / total;
        double width = (double) b.right() - b.left();
        double l = b.left();
        location =
            new BBoxLocation(
                b.top(),
                TextNormalizer.rustRoundToInt(l + s * width),
                b.bottom(),
                TextNormalizer.rustRoundToInt(l + e * width));
      }
      result.add(new Match(location, nu.unit.sourceIndex(), text, valChars, 1.0));
    }
    return result;
  }

  /** ASCII lowercase（对应 Rust to_ascii_lowercase：A-Z → a-z，其余不变）。 */
  private static String asciiLower(String s) {
    StringBuilder out = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      out.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
    }
    return out.toString();
  }

  /** Rust {@code eq_ignoring_leading_space}: 剥掉前导空格后是否相等。 */
  private static boolean eqIgnoringLeadingSpace(Seq a, Seq b) {
    int s = 0;
    while (s < a.len() && a.isSpace(s)) {
      s++;
    }
    return a.slice(s, a.len()).equals(b);
  }

  /** Rust {@code build_value_matches}: 产出 value 区间覆盖的所有 unit 的 Match。 */
  private static List<Match> buildValueMatches(
      Prepared prepared,
      int vStart,
      int vEnd,
      Seq valueSeq,
      int score,
      double coverage) {
    List<Match> result = new ArrayList<>();
    for (NormUnit nu : overlappingUnits(prepared, vStart, vEnd)) {
      Location location = nu.unit.location();
      // Offset value-level refinement.
      if (location instanceof OffsetLocation) {
        int cs = Math.max(vStart, nu.fullStart) - nu.fullStart;
        int ce = Math.min(vEnd, nu.fullEnd) - nu.fullStart;
        if (cs < ce) {
          long bs = nu.sourceMap[cs];
          long be = nu.sourceMap[ce];
          location =
              new OffsetLocation(
                  Utf8.charCountPrefixAtByteOffset(nu.unit.text(), bs),
                  Utf8.charCountPrefixAtByteOffset(nu.unit.text(), be));
        }
      }
      result.add(new Match(location, nu.unit.sourceIndex(), nu.unit.text(), score, coverage));
    }

    // 单 unit 命中时，把 bbox 细化为 value 的子框。
    if (result.size() == 1) {
      NormUnit nu = overlappingUnits(prepared, vStart, vEnd).get(0);
      Alignment unitAln = Seq.localAlign(nu.seq, valueSeq, false, GAP_OPEN, GAP_EXTEND);
      BBoxLocation box = estimateBbox(nu.unit.location(), nu.seq.len(), unitAln);
      if (box != null) {
        Match m = result.get(0);
        result.set(0, new Match(box, m.sourceIndex(), m.text(), m.score(), m.coverage()));
      }
    }
    return result;
  }

  /** Rust {@code build_block_matches}: 产出 context 区间覆盖的所有 unit 的块级 Match。 */
  private static List<Match> buildBlockMatches(
      Prepared prepared, int start, int end, int score, double coverage) {
    List<Match> result = new ArrayList<>();
    for (NormUnit nu : overlappingUnits(prepared, start, end)) {
      result.add(
          new Match(
              nu.unit.location(), nu.unit.sourceIndex(), nu.unit.text(), score, coverage));
    }
    return result;
  }

  /**
   * Rust {@code exact_value_units}: 在 context 覆盖范围内找归一化整串 == value
   * 的 unit（整串相等优先）。value 原文以 fold-to-space 字符开头（负数/货币符号）
   * 时，剥掉 unit 的前导 synthetic 空格再比较；否则严格相等。
   */
  private static List<Match> exactValueUnits(
      Prepared prepared, int start, int end, String value, Seq valueSeq) {
    boolean leadingFold =
        !value.isEmpty() && TextNormalizer.foldsToSpace(value.codePointAt(0));
    List<Match> result = new ArrayList<>();
    for (NormUnit nu : overlappingUnits(prepared, start, end)) {
      boolean exact =
          leadingFold ? eqIgnoringLeadingSpace(nu.seq, valueSeq) : nu.seq.equals(valueSeq);
      if (exact) {
        result.add(
            new Match(
                nu.unit.location(),
                nu.unit.sourceIndex(),
                nu.unit.text(),
                valueSeq.len(),
                1.0));
      }
    }
    return result;
  }

  // ---------------------------------------------------------------------
  // Units JSON parsing (mirrors Rust FfiUnit / Location serde)
  // ---------------------------------------------------------------------

  private static JsonNode readRoot(String json) {
    try {
      JsonNode arr = MAPPER.readTree(json);
      if (arr == null || arr.isMissingNode()) {
        throw new IllegalArgumentException("EOF while parsing a value");
      }
      return arr;
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalArgumentException("bad JSON", e);
    }
  }

  /** Parse FFI wire JSON units array into {@link TextUnit}s (strict, serde_json-like). */
  public static List<TextUnit> parseUnits(String unitsJson) {
    try {
      JsonNode arr = readRoot(unitsJson);
      if (!arr.isArray()) {
        throw new IllegalArgumentException("units JSON must be an array");
      }
      List<TextUnit> units = new ArrayList<>();
      for (JsonNode node : arr) {
        units.add(parseUnit(node));
      }
      return units;
    } catch (IllegalArgumentException e) {
      throw e;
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
              requireUsize(node, "offset_start"), requireUsize(node, "offset_end"));
          default -> throw new IllegalArgumentException("unknown location kind: " + kind);
        };
    return new TextUnit(text, location, sourceIndex);
  }

  private static JsonNode requireField(JsonNode node, String name) {
    JsonNode v = node.get(name);
    if (v == null || v.isNull()) {
      throw new IllegalArgumentException("missing field `" + name + "`");
    }
    return v;
  }

  private static String requireString(JsonNode node, String name) {
    JsonNode v = requireField(node, name);
    if (!v.isTextual()) {
      throw new IllegalArgumentException("field `" + name + "` must be a string");
    }
    return v.textValue();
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

  private static long requireUsize(JsonNode node, String name) {
    long v = requireLong(node, name);
    if (v < 0) {
      throw new IllegalArgumentException("field `" + name + "` out of range");
    }
    return v;
  }

  // ---------------------------------------------------------------------
  // Wire output
  // ---------------------------------------------------------------------

  /** serde_json-compatible string escaping (lowercase hex escapes for control chars). */
  private static void appendJsonString(StringBuilder out, String s) {
    out.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\b' -> out.append("\\b");
        case '\f' -> out.append("\\f");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20) {
            out.append("\\u00");
            out.append(Character.forDigit((c >> 4) & 0xF, 16));
            out.append(Character.forDigit(c & 0xF, 16));
          } else {
            out.append(c);
          }
        }
      }
    }
    out.append('"');
  }

  private static void appendMatchJson(StringBuilder out, Match match) {
    out.append("{\"source_index\":").append(match.sourceIndex());
    out.append(",\"score\":").append(match.score());
    out.append(",\"coverage\":").append(match.coverage());
    out.append(",\"text\":");
    appendJsonString(out, match.text());
    Location location = match.location();
    out.append(",\"kind\":");
    appendJsonString(out, location.kind());
    if (location instanceof TimeLocation t) {
      out.append(",\"start_ms\":").append(t.startMs());
      out.append(",\"end_ms\":").append(t.endMs());
    } else if (location instanceof BBoxLocation b) {
      out.append(",\"top\":").append(b.top());
      out.append(",\"left\":").append(b.left());
      out.append(",\"bottom\":").append(b.bottom());
      out.append(",\"right\":").append(b.right());
    } else if (location instanceof CellLocation c) {
      out.append(",\"sheet\":");
      appendJsonString(out, c.sheet());
      out.append(",\"row\":").append(c.row());
      out.append(",\"col\":").append(c.col());
      out.append(",\"end_row\":").append(c.endRow());
      out.append(",\"end_col\":").append(c.endCol());
    } else if (location instanceof SelectorLocation s) {
      out.append(",\"selector\":");
      appendJsonString(out, s.selector());
    } else if (location instanceof OffsetLocation o) {
      out.append(",\"offset_start\":").append(o.start());
      out.append(",\"offset_end\":").append(o.end());
    }
    out.append('}');
  }

  // ---------------------------------------------------------------------
  // JSON wire helpers (mirror ffi.rs)
  // ---------------------------------------------------------------------

  /** Locate one context/value; returns the FFI-shaped JSON array. */
  public static String locate(String unitsJson, String context, String value, boolean precise) {
    return locate(unitsJson, context, value, precise, DEFAULT_VALUE_COVERAGE, true);
  }

  /** Locate one context/value with an explicit fallback switch (default coverage). */
  public static String locate(
      String unitsJson, String context, String value, boolean precise, boolean fallbackToContext) {
    return locate(
        unitsJson, context, value, precise, DEFAULT_VALUE_COVERAGE, fallbackToContext);
  }

  /** Locate one context/value with an explicit value-coverage threshold. */
  public static String locate(
      String unitsJson, String context, String value, boolean precise, double valueCoverage) {
    return locate(unitsJson, context, value, precise, valueCoverage, true);
  }

  /** Locate one context/value with explicit value coverage and fallback switch. */
  public static String locate(
      String unitsJson,
      String context,
      String value,
      boolean precise,
      double valueCoverage,
      boolean fallbackToContext) {
    List<TextUnit> units = parseUnits(unitsJson);
    Prepared prepared = prepareUnits(units);
    List<Match> matches =
        locateWithCoverage(prepared, context, value, precise, valueCoverage, fallbackToContext);
    StringBuilder out = new StringBuilder();
    out.append('[');
    for (int i = 0; i < matches.size(); i++) {
      if (i > 0) {
        out.append(',');
      }
      appendMatchJson(out, matches.get(i));
    }
    out.append(']');
    return out.toString();
  }

  private record Query(
      String context, String value, boolean precise, double valueCoverage, boolean fallbackToContext) {}

  private record QueryResult(String context, String value, List<Match> matches) {}

  /** Batch locate, returning the FFI-shaped {@code [{"context","value","matches":[...]}]}. */
  public static String locateMany(String unitsJson, String queriesJson) {
    List<TextUnit> units = parseUnits(unitsJson);
    Prepared prepared = prepareUnits(units);
    List<Query> queries = parseQueries(queriesJson);

    List<QueryResult> results = new ArrayList<>(queries.size());
    for (Query q : queries) {
      List<Match> matches =
          locateWithCoverage(
              prepared,
              q.context(),
              q.value(),
              q.precise(),
              q.valueCoverage(),
              q.fallbackToContext());
      results.add(new QueryResult(q.context(), q.value(), matches));
    }

    StringBuilder out = new StringBuilder();
    out.append('[');
    for (int i = 0; i < results.size(); i++) {
      if (i > 0) {
        out.append(',');
      }
      QueryResult r = results.get(i);
      out.append("{\"context\":");
      appendJsonString(out, r.context());
      out.append(",\"value\":");
      appendJsonString(out, r.value());
      out.append(",\"matches\":[");
      for (int j = 0; j < r.matches().size(); j++) {
        if (j > 0) {
          out.append(',');
        }
        appendMatchJson(out, r.matches().get(j));
      }
      out.append("]}");
    }
    out.append(']');
    return out.toString();
  }

  private static List<Query> parseQueries(String queriesJson) {
    JsonNode arr = readRoot(queriesJson);
    if (!arr.isArray()) {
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
        value = vn.textValue();
      }
      boolean precise = false;
      if (node.has("precise")) {
        JsonNode pn = node.get("precise");
        if (!pn.isBoolean()) {
          throw new IllegalArgumentException("field `precise` must be a boolean");
        }
        precise = pn.booleanValue();
      }
      double valueCoverage = DEFAULT_VALUE_COVERAGE;
      if (node.has("value_coverage")) {
        JsonNode cn = node.get("value_coverage");
        if (!cn.isNumber()) {
          throw new IllegalArgumentException("field `value_coverage` must be a number");
        }
        valueCoverage = cn.doubleValue();
      }
      boolean fallbackToContext = true;
      if (node.has("fallback_to_context")) {
        JsonNode fn = node.get("fallback_to_context");
        if (!fn.isBoolean()) {
          throw new IllegalArgumentException("field `fallback_to_context` must be a boolean");
        }
        fallbackToContext = fn.booleanValue();
      }
      out.add(new Query(context, value, precise, valueCoverage, fallbackToContext));
    }
    return out;
  }
}
