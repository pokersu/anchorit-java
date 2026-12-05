package com.ancorit.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Markdown post-processing utilities — the Java port of anchorite's
 * {@code markdown.py}.
 */
public final class Markdown {

  private static final Pattern TABLE_FIGURE = Pattern.compile("<!--(table|figure)-->");

  private Markdown() {}

  /**
   * Renumber {@code <!--table-->} and {@code <!--figure-->} markers across
   * chunks (e.g. {@code <!--table-->} -> {@code <!--table: 1-->}).
   */
  public static List<String> renumberMarkers(List<String> markdownChunks) {
    Map<String, Integer> counters = new HashMap<>();
    List<String> result = new ArrayList<>();
    for (String chunk : markdownChunks) {
      Matcher m = TABLE_FIGURE.matcher(chunk);
      StringBuffer sb = new StringBuffer();
      while (m.find()) {
        String kind = m.group(1);
        counters.merge(kind, 1, Integer::sum);
        m.appendReplacement(sb, Matcher.quoteReplacement("<!--" + kind + ": " + counters.get(kind) + "-->"));
      }
      m.appendTail(sb);
      result.add(sb.toString());
    }
    return result;
  }
}
