package com.ancorit.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes {@code <span>} annotation tags and builds a validation map — the Java
 * port of Rust {@code annotate::strip}.
 */
public final class Stripper {

  // Matches either <span data-location="..."> or <span data-bbox="..." data-page="N">.
  private static final Pattern TOKEN =
      Pattern.compile(
          "(?<start><span data-(?:location=\"(?<loc>[^\"]*)\"|bbox=\"(?<bbox>[^\"]*)\"\\s+data-page=\"(?<page>\\d+)\")>)"
              + "|(?<end></span>)",
          Pattern.UNICODE_CHARACTER_CLASS);

  private Stripper() {}

  public static StrippedMarkdown strip(String annotated) {
    StringBuilder plain = new StringBuilder();
    List<ValidationSpan> validationMap = new ArrayList<>();
    List<long[]> stack = new ArrayList<>(); // {start_plain_pos, location index}
    List<Location> pendingLocations = new ArrayList<>();

    int lastPos = 0;
    long plainPos = 0;
    Matcher m = TOKEN.matcher(annotated);
    while (m.find()) {
      String segment = annotated.substring(lastPos, m.start());
      plain.append(segment);
      plainPos += Utf8.byteLength(segment);

      if (m.group("start") != null) {
        Location loc;
        if (m.group("loc") != null) {
          loc = Locations.parse(m.group("loc"));
        } else {
          int[] b = parseBbox(m.group("bbox"));
          loc = new BBoxLocation(b[0], b[1], b[2], b[3]);
        }
        pendingLocations.add(loc);
        stack.add(new long[] {plainPos, pendingLocations.size() - 1});
      } else if (!stack.isEmpty()) {
        long[] entry = stack.remove(stack.size() - 1);
        validationMap.add(new ValidationSpan(entry[0], plainPos, pendingLocations.get((int) entry[1])));
      }
      lastPos = m.end();
    }
    plain.append(annotated, lastPos, annotated.length());

    validationMap.sort((a, b) -> Long.compare(a.start(), b.start()));
    return new StrippedMarkdown(plain.toString(), validationMap);
  }

  private static int[] parseBbox(String s) {
    String[] p = s.split(",", -1);
    return new int[] {
      Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])
    };
  }
}
