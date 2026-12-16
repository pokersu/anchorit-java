package com.ancorit.core;

import com.ancorit.core.alignment.SeqSmith;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared text normalization for fuzzy alignment — the Java port of anchorite's
 * {@code normalize.py}. Each code point is NFKD-decomposed, then reduced to the
 * alphabet {@code [a-z0-9]}. Strict mode collapses runs of non-alphanumeric
 * characters to a single space; loose mode drops them entirely.
 */
public final class TextNormalizer {

  private TextNormalizer() {}

  /** Lowercase ASCII + digits + space (anchorite's {@code ALIGN_ALPHABET_STRICT}). */
  public static final String ALIGN_ALPHABET_STRICT = "abcdefghijklmnopqrstuvwxyz0123456789 ";

  /** Lowercase ASCII + digits (anchorite's {@code ALIGN_ALPHABET_LOOSE}). */
  public static final String ALIGN_ALPHABET_LOOSE = "abcdefghijklmnopqrstuvwxyz0123456789";

  public static final int[][] SCORE_MATRIX_STRICT =
      SeqSmith.makeScoreMatrix(ALIGN_ALPHABET_STRICT, 1, -1);

  public static final int[][] SCORE_MATRIX_LOOSE =
      SeqSmith.makeScoreMatrix(ALIGN_ALPHABET_LOOSE, 1, -1);

  /** HTML comments / tags (anchorite's {@code _HTML_TAG_RE}). */
  private static final Pattern HTML_TAG =
      Pattern.compile("<!--.*?-->|</?[A-Za-z][A-Za-z0-9:-]*(?:\\s[^<>]*)?/?>", Pattern.DOTALL | Pattern.UNICODE_CHARACTER_CLASS);

  /** Inline Markdown links {@code [text](url)} (anchorite's {@code _MD_LINK_RE}). */
  private static final Pattern MD_LINK = Pattern.compile("\\[([^\\]\\n]+)\\]\\(([^)\\n]*)\\)", Pattern.UNICODE_CHARACTER_CLASS);

  /** ASCII-only lowercase: A-Z become a-z, everything else is unchanged (mirrors
   *  the Rust port's {@code to_ascii_lowercase}, avoiding multi-char Unicode folds). */
  private static int asciiLower(int cp) {
    return (cp >= 'A' && cp <= 'Z') ? cp + ('a' - 'A') : cp;
  }

  /** True for Unicode general-category M* (combining marks); mirrors Rust is_mark. */
  static boolean isCombiningMark(int cp) {
    int type = Character.getType(cp);
    return type == Character.NON_SPACING_MARK
        || type == Character.COMBINING_SPACING_MARK
        || type == Character.ENCLOSING_MARK;
  }

  /**
   * Mirrors Rust {@code char::is_alphanumeric}: the Alphabetic property or
   * general category N* (Nd / Nl / No). Java's {@link Character#isLetterOrDigit}
   * only covers L* + Nd and differs on Nl / No / Other_Alphabetic.
   */
  static boolean isRustAlphanumeric(int cp) {
    if (Character.isAlphabetic(cp)) {
      return true;
    }
    int type = Character.getType(cp);
    return type == Character.DECIMAL_DIGIT_NUMBER
        || type == Character.LETTER_NUMBER
        || type == Character.OTHER_NUMBER;
  }

  /**
   * Mirrors Rust {@code char::is_whitespace} (Unicode White_Space property),
   * matching {@code str::trim} / {@code trim_start} / {@code trim_end}.
   */
  static boolean isRustWhitespace(int cp) {
    return (cp >= 0x09 && cp <= 0x0D)
        || cp == 0x20
        || cp == 0x85
        || cp == 0xA0
        || cp == 0x1680
        || (cp >= 0x2000 && cp <= 0x200A)
        || cp == 0x2028
        || cp == 0x2029
        || cp == 0x202F
        || cp == 0x205F
        || cp == 0x3000;
  }

  /** Mirrors Rust {@code str::trim}. */
  static String rustTrim(String s) {
    int start = rustTrimStartIndex(s);
    int end = rustTrimEndIndex(s, start);
    return s.substring(start, end);
  }

  /** Mirrors Rust {@code str::trim_start}. */
  static String rustTrimStart(String s) {
    return s.substring(rustTrimStartIndex(s));
  }

  /** Mirrors Rust {@code s.trim().is_empty()}: true when every code point is Rust whitespace. */
  static boolean isRustBlank(String s) {
    for (int i = 0; i < s.length(); ) {
      int cp = s.codePointAt(i);
      if (!isRustWhitespace(cp)) {
        return false;
      }
      i += Character.charCount(cp);
    }
    return true;
  }

  /** Mirrors Rust {@code f64::round} (ties away from zero). */
  static double rustRound(double x) {
    if (Double.isNaN(x) || Double.isInfinite(x) || x == 0.0) {
      return x;
    }
    if (x > 0) {
      double f = Math.floor(x);
      return (x - f >= 0.5) ? f + 1.0 : f;
    }
    double c = Math.ceil(x);
    return (c - x >= 0.5) ? c - 1.0 : c;
  }

  /** Mirrors Rust {@code x.round() as i64} (saturating cast). */
  static long rustRoundToLong(double x) {
    if (Double.isNaN(x)) {
      return 0L;
    }
    double r = rustRound(x);
    if (r >= 9223372036854775808.0) {
      return Long.MAX_VALUE;
    }
    if (r <= -9223372036854775808.0) {
      return Long.MIN_VALUE;
    }
    return (long) r;
  }

  /** Mirrors Rust {@code x.round() as i32} (saturating cast). */
  static int rustRoundToInt(double x) {
    if (Double.isNaN(x)) {
      return 0;
    }
    double r = rustRound(x);
    if (r >= 2147483648.0) {
      return Integer.MAX_VALUE;
    }
    if (r <= -2147483648.0) {
      return Integer.MIN_VALUE;
    }
    return (int) r;
  }

  /**
   * Mirrors Rust {@code str::parse::<i64>()}: optional sign, ASCII digits,
   * no surrounding space, overflow fails; returns {@code fallback} on failure.
   */
  static long parseRustLong(String s, long fallback) {
    if (s == null || s.isEmpty()) {
      return fallback;
    }
    int i = 0;
    int n = s.length();
    if (s.charAt(0) == '+' || s.charAt(0) == '-') {
      i = 1;
    }
    if (i >= n) {
      return fallback;
    }
    for (int j = i; j < n; j++) {
      char c = s.charAt(j);
      if (c < '0' || c > '9') {
        return fallback;
      }
    }
    try {
      return Long.parseLong(s);
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  /**
   * Mirrors Rust {@code s.parse::<usize>().ok()} on a 64-bit target; values
   * above {@code Long.MAX_VALUE} saturate to {@code Long.MAX_VALUE} (only used
   * for byte-index bounds checks, where any such value is out of range).
   * Returns {@code null} when parsing fails.
   */
  static Long parseRustUsize(String s) {
    if (s == null || s.isEmpty()) {
      return null;
    }
    int i = (s.charAt(0) == '+') ? 1 : 0;
    if (i >= s.length()) {
      return null;
    }
    for (int j = i; j < s.length(); j++) {
      char c = s.charAt(j);
      if (c < '0' || c > '9') {
        return null;
      }
    }
    try {
      java.math.BigInteger v = new java.math.BigInteger(s.substring(i));
      java.math.BigInteger max = java.math.BigInteger.valueOf(Long.MAX_VALUE);
      return v.compareTo(max) > 0 ? Long.MAX_VALUE : v.longValue();
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** Mirrors Rust {@code str::lines()} ({@code \n} / {@code \r\n}; trailing newline adds no line). */
  static List<String> rustLines(String s) {
    List<String> lines = new ArrayList<>();
    int n = s.length();
    int start = 0;
    for (int i = 0; i < n; i++) {
      if (s.charAt(i) == '\n') {
        int end = i;
        if (end > start && s.charAt(end - 1) == '\r') {
          end--;
        }
        lines.add(s.substring(start, end));
        start = i + 1;
      }
    }
    if (start < n) {
      lines.add(s.substring(start));
    }
    return lines;
  }

  /** Mirrors Rust {@code &str} Ord: lexicographic comparison by Unicode code point. */
  static int rustStringCompare(String a, String b) {
    int i = 0;
    int j = 0;
    while (i < a.length() && j < b.length()) {
      int ca = a.codePointAt(i);
      int cb = b.codePointAt(j);
      if (ca != cb) {
        return Integer.compare(ca, cb);
      }
      i += Character.charCount(ca);
      j += Character.charCount(cb);
    }
    return Boolean.compare(i < a.length(), j < b.length());
  }

  /** UTF-8 encoded length of one code point. */
  static int utf8Len(int cp) {
    if (cp <= 0x7F) {
      return 1;
    }
    if (cp <= 0x7FF) {
      return 2;
    }
    if (cp <= 0xFFFF) {
      return 3;
    }
    return 4;
  }

  private static int rustTrimStartIndex(String s) {
    int i = 0;
    while (i < s.length()) {
      int cp = s.codePointAt(i);
      if (!isRustWhitespace(cp)) {
        break;
      }
      i += Character.charCount(cp);
    }
    return i;
  }

  private static int rustTrimEndIndex(String s, int start) {
    int end = s.length();
    while (end > start) {
      int cp = s.codePointBefore(end);
      if (!isRustWhitespace(cp)) {
        break;
      }
      end -= Character.charCount(cp);
    }
    return end;
  }

  /**
   * True when a char folds to a space in strict normalization: its NFKD
   * decomposition contains neither an alphanumeric code point nor a combining
   * mark (mirrors Rust {@code folds_to_space}).
   */
  public static boolean foldsToSpace(int cp) {
    String decomposed =
        java.text.Normalizer.normalize(
            new String(Character.toChars(cp)), java.text.Normalizer.Form.NFKD);
    for (int k = 0; k < decomposed.length(); ) {
      int d = decomposed.codePointAt(k);
      k += Character.charCount(d);
      if (isRustAlphanumeric(d) || isCombiningMark(d)) {
        return false;
      }
    }
    return true;
  }

  /**
   * NFKD-decompose a code point and return the lowercase alphanumeric letters it
   * contributes (anchorite's {@code nfkd_alnum}; Unicode letters and digits are
   * preserved, ASCII is lowercased as before).
   */
  public static String nfkdAlnum(int cp) {
    String decomposed =
        java.text.Normalizer.normalize(new String(Character.toChars(cp)), java.text.Normalizer.Form.NFKD);
    StringBuilder out = new StringBuilder();
    for (int k = 0; k < decomposed.length(); ) {
      int dcp = decomposed.codePointAt(k);
      int dcount = Character.charCount(dcp);
      int lower = asciiLower(dcp);
      if (isRustAlphanumeric(lower)) {
        out.appendCodePoint(lower);
      }
      k += dcount;
    }
    return out.toString();
  }

  /**
   * Return the sorted, merged character spans whose content is zero-width for
   * alignment: HTML comments/tags and the wrapper portions of inline Markdown
   * links (anchorite's {@code strip_spans}).
   */
  public static List<Span> stripSpans(String text) {
    long[] byteAt = Utf8.byteOffsets(text);
    List<Span> spans = new ArrayList<>();
    Matcher tagMatcher = HTML_TAG.matcher(text);
    while (tagMatcher.find()) {
      spans.add(new Span(byteAt[tagMatcher.start()], byteAt[tagMatcher.end()]));
    }
    Matcher linkMatcher = MD_LINK.matcher(text);
    while (linkMatcher.find()) {
      spans.add(new Span(byteAt[linkMatcher.start()], byteAt[linkMatcher.start(1)])); // leading '['
      spans.add(new Span(byteAt[linkMatcher.end(1)], byteAt[linkMatcher.end()])); // trailing '](url)'
    }
    spans.sort(Span::compareTo);
    List<Span> merged = new ArrayList<>();
    for (Span s : spans) {
      if (!merged.isEmpty() && merged.get(merged.size() - 1).end() >= s.start()) {
        Span last = merged.get(merged.size() - 1);
        merged.set(merged.size() - 1, new Span(last.start(), Math.max(last.end(), s.end())));
      } else {
        merged.add(s);
      }
    }
    return merged;
  }

  public static NormalizedText strict(String source) {
    return strict(source, false);
  }

  public static NormalizedText strict(String source, boolean stripHtml) {
    List<Span> skipSpans = stripHtml ? stripSpans(source) : List.of();
    int skipIdx = 0;

    StringBuilder out = new StringBuilder();
    List<Long> map = new ArrayList<>();
    long[] byteAt = Utf8.byteOffsets(source);

    boolean pendingSpace = false;
    int i = 0;
    int n = source.length();
    while (i < n) {
      long bytePos = byteAt[i];
      if (skipIdx < skipSpans.size() && bytePos == skipSpans.get(skipIdx).start()) {
        long skipEnd = skipSpans.get(skipIdx).end();
        while (i < n && byteAt[i] < skipEnd) {
          i += Character.charCount(source.codePointAt(i));
        }
        skipIdx++;
        continue;
      }
      int cp = source.codePointAt(i);
      int charCount = Character.charCount(cp);
      String decomposed =
          java.text.Normalizer.normalize(new String(Character.toChars(cp)), java.text.Normalizer.Form.NFKD);

      for (int k = 0; k < decomposed.length(); ) {
        int dcp = decomposed.codePointAt(k);
        int dcount = Character.charCount(dcp);
        int lower = asciiLower(dcp);
        if (isRustAlphanumeric(lower)) {
          out.appendCodePoint(lower);
          map.add(bytePos);
          pendingSpace = false;
        } else if (!isCombiningMark(dcp)) {
          if (!pendingSpace && out.length() > 0) {
            out.append(' ');
            map.add(bytePos);
            pendingSpace = true;
          }
        }
        k += dcount;
      }
      i += charCount;
    }

    return new NormalizedText(toCodepoints(out), toMap(map, byteAt[n]), ALIGN_ALPHABET_STRICT);
  }

  /**
   * Trim leading/trailing spaces from a normalized sequence, mirroring
   * anchorite's {@code _NormalizedSpan._trim}: the source map is sliced so its
   * sentinel points at the trim boundary rather than the full source length.
   */
  public static NormalizedText trim(NormalizedText nt) {
    int[] cps = nt.codepoints();
    long[] map = nt.sourceMap();

    int left = 0;
    while (left < cps.length && cps[left] == ' ') {
      left++;
    }
    int right = 0;
    while (right < cps.length - left && cps[cps.length - 1 - right] == ' ') {
      right++;
    }

    int newLen = cps.length - left - right;
    int[] newCps = java.util.Arrays.copyOfRange(cps, left, left + newLen);
    long[] newMap;
    if (right == 0) {
      newMap = java.util.Arrays.copyOfRange(map, left, map.length);
    } else {
      newMap = java.util.Arrays.copyOfRange(map, left, map.length - right);
    }
    return new NormalizedText(newCps, newMap, nt.alphabet());
  }

  public static NormalizedText loose(String source) {
    return loose(source, false);
  }

  public static NormalizedText loose(String source, boolean stripHtml) {
    List<Span> skipSpans = stripHtml ? stripSpans(source) : List.of();
    int skipIdx = 0;

    StringBuilder out = new StringBuilder();
    List<Long> map = new ArrayList<>();
    long[] byteAt = Utf8.byteOffsets(source);

    int i = 0;
    int n = source.length();
    while (i < n) {
      long bytePos = byteAt[i];
      if (skipIdx < skipSpans.size() && bytePos == skipSpans.get(skipIdx).start()) {
        long skipEnd = skipSpans.get(skipIdx).end();
        while (i < n && byteAt[i] < skipEnd) {
          i += Character.charCount(source.codePointAt(i));
        }
        skipIdx++;
        continue;
      }
      int cp = source.codePointAt(i);
      int charCount = Character.charCount(cp);
      String decomposed =
          java.text.Normalizer.normalize(new String(Character.toChars(cp)), java.text.Normalizer.Form.NFKD);

      for (int k = 0; k < decomposed.length(); ) {
        int dcp = decomposed.codePointAt(k);
        int dcount = Character.charCount(dcp);
        int lower = asciiLower(dcp);
        if (isRustAlphanumeric(lower)) {
          out.appendCodePoint(lower);
          map.add(bytePos);
        }
        k += dcount;
      }
      i += charCount;
    }

    return new NormalizedText(toCodepoints(out), toMap(map, byteAt[n]), ALIGN_ALPHABET_LOOSE);
  }

  private static int[] toCodepoints(StringBuilder sb) {
    return sb.toString().codePoints().toArray();
  }

  private static long[] toMap(List<Long> map, long sourceByteLength) {
    long[] sourceMap = new long[map.size() + 1];
    for (int j = 0; j < map.size(); j++) {
      sourceMap[j] = map.get(j);
    }
    sourceMap[sourceMap.length - 1] = sourceByteLength;
    return sourceMap;
  }
}
