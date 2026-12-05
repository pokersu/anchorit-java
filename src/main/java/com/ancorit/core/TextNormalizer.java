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
      Pattern.compile("<!--.*?-->|</?[A-Za-z][A-Za-z0-9:-]*(?:\\s[^<>]*)?/?>", Pattern.DOTALL);

  /** Inline Markdown links {@code [text](url)} (anchorite's {@code _MD_LINK_RE}). */
  private static final Pattern MD_LINK = Pattern.compile("\\[([^\\]\\n]+)\\]\\(([^)\\n]*)\\)");

  /** ASCII-only lowercase: A-Z become a-z, everything else is unchanged (mirrors
   *  the Rust port's {@code to_ascii_lowercase}, avoiding multi-char Unicode folds). */
  private static int asciiLower(int cp) {
    return (cp >= 'A' && cp <= 'Z') ? cp + ('a' - 'A') : cp;
  }

  /** True for Unicode general-category M* (combining marks). */
  private static boolean isCombiningMark(int cp) {
    int type = Character.getType(cp);
    return type == Character.NON_SPACING_MARK
        || type == Character.COMBINING_SPACING_MARK
        || type == Character.ENCLOSING_MARK;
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
      if (Character.isLetterOrDigit(lower)) {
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
    List<Span> spans = new ArrayList<>();
    Matcher tagMatcher = HTML_TAG.matcher(text);
    while (tagMatcher.find()) {
      spans.add(new Span(tagMatcher.start(), tagMatcher.end()));
    }
    Matcher linkMatcher = MD_LINK.matcher(text);
    while (linkMatcher.find()) {
      spans.add(new Span(linkMatcher.start(), linkMatcher.start(1))); // leading '['
      spans.add(new Span(linkMatcher.end(1), linkMatcher.end())); // trailing '](url)'
    }
    spans.sort(Comparator.comparingInt(Span::start));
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
    List<Integer> map = new ArrayList<>();

    boolean pendingSpace = false;
    int i = 0;
    int n = source.length();
    while (i < n) {
      if (skipIdx < skipSpans.size() && i == skipSpans.get(skipIdx).start()) {
        i = skipSpans.get(skipIdx).end();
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
        if (Character.isLetterOrDigit(lower)) {
          out.appendCodePoint(lower);
          map.add(i);
          pendingSpace = false;
        } else if (!isCombiningMark(dcp)) {
          if (!pendingSpace && out.length() > 0) {
            out.append(' ');
            map.add(i);
            pendingSpace = true;
          }
        }
        k += dcount;
      }
      i += charCount;
    }

    return new NormalizedText(toCodepoints(out), toMap(map, n), ALIGN_ALPHABET_STRICT);
  }

  /**
   * Trim leading/trailing spaces from a normalized sequence, mirroring
   * anchorite's {@code _NormalizedSpan._trim}: the source map is sliced so its
   * sentinel points at the trim boundary rather than the full source length.
   */
  public static NormalizedText trim(NormalizedText nt) {
    int[] cps = nt.codepoints();
    int[] map = nt.sourceMap();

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
    int[] newMap;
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
    List<Integer> map = new ArrayList<>();

    int i = 0;
    int n = source.length();
    while (i < n) {
      if (skipIdx < skipSpans.size() && i == skipSpans.get(skipIdx).start()) {
        i = skipSpans.get(skipIdx).end();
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
        if (Character.isLetterOrDigit(lower)) {
          out.appendCodePoint(lower);
          map.add(i);
        }
        k += dcount;
      }
      i += charCount;
    }

    return new NormalizedText(toCodepoints(out), toMap(map, n), ALIGN_ALPHABET_LOOSE);
  }

  private static int[] toCodepoints(StringBuilder sb) {
    return sb.toString().codePoints().toArray();
  }

  private static int[] toMap(List<Integer> map, int sourceLength) {
    int[] sourceMap = new int[map.size() + 1];
    for (int j = 0; j < map.size(); j++) {
      sourceMap[j] = map.get(j);
    }
    sourceMap[sourceMap.length - 1] = sourceLength;
    return sourceMap;
  }
}
