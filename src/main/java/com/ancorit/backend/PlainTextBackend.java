package com.ancorit.backend;

import com.ancorit.core.OffsetLocation;
import com.ancorit.core.TextUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Plain-text backend: splits a plain-text source into {@link TextUnit}s whose
 * location is the {@link OffsetLocation} (range) of each fragment.
 *
 * <p>Two granularities: {@link #fromLines} (one unit per non-blank line) and
 * {@link #fromParagraphs} (one unit per blank-line-delimited paragraph).
 * Offsets are half-open {@code [start, end)} UTF-8 byte offsets into the
 * original text (matching anchorit-rs), with leading/trailing whitespace of
 * each fragment excluded.
 */
public final class PlainTextBackend {

  private PlainTextBackend() {}

  /** One unit per non-blank line. */
  public static List<TextUnit> fromLines(String text) {
    List<TextUnit> units = new ArrayList<>();
    long[] byteAt = utf8ByteOffsets(text);
    int n = text.length();
    int order = 0;
    int lineStart = 0;
    int i = 0;
    while (i <= n) {
      boolean eol = i == n || text.charAt(i) == '\n' || text.charAt(i) == '\r';
      if (!eol) {
        i++;
        continue;
      }
      order +=
          addFragment(units, text, lineStart, i, byteAt[lineStart], byteAt[i], order);
      if (i < n && text.charAt(i) == '\r' && i + 1 < n && text.charAt(i + 1) == '\n') {
        i++;
      }
      lineStart = i + 1;
      i++;
    }
    return units;
  }

  /** One unit per blank-line-delimited paragraph. */
  public static List<TextUnit> fromParagraphs(String text) {
    List<TextUnit> units = new ArrayList<>();
    long[] byteAt = utf8ByteOffsets(text);
    int order = 0;
    int start = 0;
    int i = 0;
    int n = text.length();
    while (i < n) {
      int lineEnd = i;
      while (lineEnd < n && text.charAt(lineEnd) != '\n' && text.charAt(lineEnd) != '\r') {
        lineEnd++;
      }
      int next = lineEnd;
      if (lineEnd < n) {
        next = lineEnd + 1;
        if (text.charAt(lineEnd) == '\r' && next < n && text.charAt(next) == '\n') {
          next++;
        }
      }
      boolean lineBlank = isBlank(text, i, lineEnd);
      boolean paraBlank = isBlank(text, start, i);
      if (lineBlank && !paraBlank) {
        order +=
            addFragment(units, text, start, i, byteAt[start], byteAt[i], order);
        start = next;
      }
      i = next;
    }
    if (start < n && !isBlank(text, start, n)) {
      addFragment(units, text, start, n, byteAt[start], byteAt[n], order);
    }
    return units;
  }

  /** Mirrors Rust {@code text[from..to].trim().is_empty()}. */
  private static boolean isBlank(String text, int from, int to) {
    int i = from;
    while (i < to) {
      int cp = text.codePointAt(i);
      if (!RustCompat.isWhitespace(cp)) {
        return false;
      }
      i += Character.charCount(cp);
    }
    return true;
  }

  /** UTF-8 byte offset of every UTF-16 char boundary in {@code text}. */
  private static long[] utf8ByteOffsets(String text) {
    int n = text.length();
    long[] off = new long[n + 1];
    long bytes = 0;
    int i = 0;
    while (i < n) {
      off[i] = bytes;
      int cp = text.codePointAt(i);
      int cc = Character.charCount(cp);
      if (cc == 2) {
        off[i + 1] = bytes;
      }
      bytes += RustCompat.utf8Len(cp);
      i += cc;
    }
    off[n] = bytes;
    return off;
  }

  /** Adds one fragment if {@code [from, to)} has non-whitespace; returns 1 if added, else 0. */
  private static int addFragment(
      List<TextUnit> units,
      String text,
      int from,
      int to,
      long fromByte,
      long toByte,
      int order) {
    int leading = from;
    long leadingByte = fromByte;
    while (leading < to) {
      int cp = text.codePointAt(leading);
      if (!RustCompat.isWhitespace(cp)) {
        break;
      }
      leading += Character.charCount(cp);
      leadingByte += RustCompat.utf8Len(cp);
    }
    int trailing = to;
    long trailingByte = toByte;
    while (trailing > leading) {
      int cp = text.codePointBefore(trailing);
      if (!RustCompat.isWhitespace(cp)) {
        break;
      }
      trailing -= Character.charCount(cp);
      trailingByte -= RustCompat.utf8Len(cp);
    }
    if (leading >= trailing) {
      return 0;
    }
    units.add(
        new TextUnit(
            text.substring(leading, trailing),
            new OffsetLocation(leadingByte, trailingByte),
            order));
    return 1;
  }
}
