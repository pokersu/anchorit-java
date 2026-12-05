package com.ancorit.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes {@code <span>} annotation tags and builds a validation map — the Java
 * port of anchorite's {@code strip}.
 */
public final class Stripper {

  // Matches either <span data-location="..."> or <span data-bbox="..." data-page="N">.
  private static final Pattern TOKEN =
      Pattern.compile(
          "(?<start><span data-(?:location=\"(?<loc>[^\"]*)\"|bbox=\"(?<bbox>[^\"]*)\"\\s+data-page=\"(?<page>\\d+)\")>)"
              + "|(?<end></span>)");

  private Stripper() {}

  public static StrippedMarkdown strip(String annotated) {
    StringBuilder plain = new StringBuilder();
    List<ValidationSpan> validationMap = new ArrayList<>();
    List<int[]> stack = new ArrayList<>(); // {start_plain_pos, location index}
    List<Location> pendingLocations = new ArrayList<>();

    int lastPos = 0;
    int plainPos = 0;
    Matcher m = TOKEN.matcher(annotated);
    while (m.find()) {
      plain.append(annotated, lastPos, m.start());
      plainPos += m.start() - lastPos;

      if (m.group("start") != null) {
        Location loc;
        if (m.group("loc") != null) {
          loc = parseLocation(m.group("loc"));
        } else {
          int page = Integer.parseInt(m.group("page"));
          int[] b = parseBbox(m.group("bbox"));
          loc = new BBoxLocation(b[0], b[1], b[2], b[3]);
        }
        pendingLocations.add(loc);
        stack.add(new int[] {plainPos, pendingLocations.size() - 1});
      } else if (!stack.isEmpty()) {
        int[] entry = stack.remove(stack.size() - 1);
        validationMap.add(new ValidationSpan(entry[0], plainPos, pendingLocations.get(entry[1])));
      }
      lastPos = m.end();
    }
    plain.append(annotated, lastPos, annotated.length());

    validationMap.sort((a, b) -> Integer.compare(a.start(), b.start()));
    return new StrippedMarkdown(plain.toString(), validationMap);
  }

  private static Location parseLocation(String s) {
    int colon = s.indexOf(':');
    if (colon < 0) {
      throw new IllegalArgumentException("invalid data-location: " + s);
    }
    String kind = s.substring(0, colon);
    String value = s.substring(colon + 1);
    return switch (kind) {
      case "time" -> {
        String[] p = value.split(",");
        yield new TimeLocation(Long.parseLong(p[0]), Long.parseLong(p[1]));
      }
      case "bbox" -> {
        String[] p = value.split(",");
        yield new BBoxLocation(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
      }
      case "cell" -> {
        String[] p = value.split(":");
        yield new CellLocation(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]));
      }
      case "selector" -> new SelectorLocation(value);
      case "offset" -> {
        String[] p = value.split(",");
        yield new OffsetLocation(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
      }
      default -> throw new IllegalArgumentException("unknown location kind: " + kind);
    };
  }

  private static int[] parseBbox(String s) {
    String[] groups = s.split(";");
    String[] p = groups[0].split(",");
    return new int[] {
      Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])
    };
  }
}
