package com.ancorit.backend;

import com.ancorit.core.OffsetLocation;
import com.ancorit.core.TextUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Plain-text backend: splits a plain-text source into {@link TextUnit}s whose
 * location is the {@link OffsetLocation} (character range) of each fragment.
 *
 * <p>Two granularities: {@link #fromLines} (one unit per non-blank line) and
 * {@link #fromParagraphs} (one unit per blank-line-delimited paragraph).
 * Offsets are half-open {@code [start, end)} into the original text, with
 * leading/trailing whitespace of each fragment excluded.
 */
public final class PlainTextBackend {

  private PlainTextBackend() {}

  /** One unit per non-blank line. */
  public static List<TextUnit> fromLines(String text) {
    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    int lineStart = 0;
    for (int i = 0; i <= text.length(); i++) {
      boolean eol = i == text.length() || text.charAt(i) == '\n' || text.charAt(i) == '\r';
      if (!eol) {
        continue;
      }
      order += addFragment(units, text, lineStart, i, order);
      // skip a \r\n pair
      if (i < text.length() && text.charAt(i) == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
        i++;
      }
      lineStart = i + 1;
    }
    return units;
  }

  /** One unit per blank-line-delimited paragraph. */
  public static List<TextUnit> fromParagraphs(String text) {
    List<TextUnit> units = new ArrayList<>();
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
      if (isBlank(text, i, lineEnd) && !isBlank(text, start, i)) {
        order += addFragment(units, text, start, i, order);
        start = next;
      }
      i = next;
    }
    if (start < n && !isBlank(text, start, n)) {
      addFragment(units, text, start, n, order);
    }
    return units;
  }

  private static boolean isBlank(String text, int from, int to) {
    for (int i = from; i < to; i++) {
      if (!Character.isWhitespace(text.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  /** Adds one fragment if {@code [from, to)} has non-whitespace; returns 1 if added, else 0. */
  private static int addFragment(List<TextUnit> units, String text, int from, int to, int order) {
    int leading = from;
    while (leading < to && Character.isWhitespace(text.charAt(leading))) {
      leading++;
    }
    int trailing = to;
    while (trailing > leading && Character.isWhitespace(text.charAt(trailing - 1))) {
      trailing--;
    }
    if (leading >= trailing) {
      return 0;
    }
    units.add(
        new TextUnit(
            text.substring(leading, trailing),
            new OffsetLocation(leading, trailing),
            order));
    return 1;
  }
}
