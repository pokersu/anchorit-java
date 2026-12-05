package com.ancorit.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parse Markdown into fine-grained segments — the Java port of anchorite's
 * {@code md_segments.py}.
 */
public final class MarkdownSegments {

  private static final String SUPERSCRIPT_DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹";

  private static final Set<String> ABBREVIATIONS =
      Set.of(
          "al", "fig", "figs", "eq", "eqs", "vs", "etc", "dr", "mr", "mrs", "ms", "prof",
          "inc", "ltd", "co", "jr", "sr", "jan", "feb", "mar", "apr", "jun", "jul", "aug",
          "sep", "oct", "nov", "dec", "vol", "no", "pp", "p", "ed", "eds", "ref", "refs",
          "approx", "dept", "est", "max", "min", "cf", "viz");

  private static final Pattern SENT_END =
      Pattern.compile("[.!?][" + SUPERSCRIPT_DIGITS + "]*(?:\\s+\\d[\\d,\\-]*)?\\s+(?=[A-Z])");

  private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
  private static final Pattern PAGE_MARKER = Pattern.compile("<!--page-->");
  private static final Pattern LIST_ITEM = Pattern.compile("^(\\s{0,3}(?:[-*+]|\\d+[.)]) )");
  private static final Pattern SUPER_PREFIX = Pattern.compile("^[" + SUPERSCRIPT_DIGITS + "]");
  private static final Pattern WORD_AT_END =
      Pattern.compile("([a-zA-Z]+)[" + SUPERSCRIPT_DIGITS + "0-9,\\-]*$");

  private MarkdownSegments() {}

  public static List<MarkdownSegment> parseMarkdownSegments(String markdown) {
    // Ensure each <!--page--> marker sits in its own blank-line-delimited block.
    markdown = markdown.replaceAll("(?<!\\n\\n)(<!--page-->)", "\n\n$1");
    markdown = markdown.replaceAll("(<!--page-->)(?!\\n)", "$1\n\n");

    boolean hasMarkers = PAGE_MARKER.matcher(markdown).find();
    List<MarkdownSegment> segments = new ArrayList<>();
    int markerPage = -1;
    int blockStart = 0;

    Pattern blockSplit = Pattern.compile("\\n{2,}|\\Z");
    Matcher blockMatcher = blockSplit.matcher(markdown);
    while (blockMatcher.find()) {
      String blockRaw = markdown.substring(blockStart, blockMatcher.start());
      int mdStart = blockStart;
      int mdEnd = blockMatcher.start();
      blockStart = blockMatcher.end();

      Matcher pm = PAGE_MARKER.matcher(blockRaw);
      while (pm.find()) {
        markerPage++;
      }

      Integer page;
      if (hasMarkers) {
        if (markerPage < 0) {
          continue; // pre-marker content is unpinned
        }
        page = markerPage;
      } else {
        page = null;
      }

      String text = COMMENT.matcher(blockRaw).replaceAll("").strip();
      segments.addAll(segmentsFromBlock(text, page, mdStart, mdEnd));
    }
    return segments;
  }

  private static List<MarkdownSegment> segmentsFromBlock(
      String blockText, Integer page, int mdStart, int mdEnd) {
    String text = blockText.strip();
    if (text.isEmpty()) {
      return List.of();
    }
    Function<String, MarkdownSegment> seg =
        t -> new MarkdownSegment(t.strip(), page, mdStart, mdEnd);

    List<String> lines = splitLines(text);
    List<String> nonEmpty = new ArrayList<>();
    for (String line : lines) {
      if (!line.strip().isEmpty()) {
        nonEmpty.add(line);
      }
    }
    int superCount = 0;
    for (String line : nonEmpty) {
      if (SUPER_PREFIX.matcher(line.strip()).find()) {
        superCount++;
      }
    }
    boolean isAffiliation = nonEmpty.size() > 1 && superCount >= nonEmpty.size() * 0.5;

    List<MarkdownSegment> result;
    if (Pattern.compile("^#{1,6}\\s").matcher(text).find()) {
      result = segmentsFromHeading(text, page, mdStart, mdEnd, seg);
    } else if (text.startsWith(">")) {
      result = segmentsFromBlockquote(text, seg);
    } else if (LIST_ITEM.matcher(lines.get(0)).find()) {
      result = segmentsFromList(lines, seg);
    } else if (isAffiliation) {
      result = new ArrayList<>();
      for (String line : nonEmpty) {
        result.add(seg.apply(line));
      }
    } else if (lines.get(0).contains("|")) {
      result = segmentsFromTable(lines, seg);
    } else {
      result = new ArrayList<>();
      for (String s : splitSentences(text)) {
        result.add(seg.apply(s));
      }
    }
    return result;
  }

  private static List<MarkdownSegment> segmentsFromHeading(
      String text, Integer page, int mdStart, int mdEnd, Function<String, MarkdownSegment> seg) {
    List<String> lines = splitLines(text);
    MarkdownSegment headingSeg = seg.apply(lines.get(0));
    List<String> restLines = new ArrayList<>(lines.subList(1, lines.size()));
    String rest = String.join("\n", restLines).strip();
    if (rest.isEmpty()) {
      return List.of(headingSeg);
    }
    List<MarkdownSegment> out = new ArrayList<>();
    out.add(headingSeg);
    out.addAll(segmentsFromBlock(rest, page, mdStart, mdEnd));
    return out;
  }

  private static List<MarkdownSegment> segmentsFromBlockquote(
      String text, Function<String, MarkdownSegment> seg) {
    List<MarkdownSegment> results = new ArrayList<>();
    for (String rawLine : splitLines(text)) {
      String stripped = rawLine.replaceAll("^>\\s?", "").strip();
      if (stripped.isEmpty()) {
        continue;
      }
      if (LIST_ITEM.matcher(stripped).find()) {
        results.add(seg.apply(stripped));
      } else {
        for (String s : splitSentences(stripped)) {
          results.add(seg.apply(s));
        }
      }
    }
    return results;
  }

  private static List<MarkdownSegment> segmentsFromList(
      List<String> lines, Function<String, MarkdownSegment> seg) {
    List<String> items = new ArrayList<>();
    List<String> current = new ArrayList<>();
    for (String line : lines) {
      if (LIST_ITEM.matcher(line).find()) {
        if (!current.isEmpty()) {
          items.add(String.join(" ", current));
        }
        current = new ArrayList<>();
        current.add(line);
      } else if (!line.strip().isEmpty()) {
        current.add(line.strip());
      }
    }
    if (!current.isEmpty()) {
      items.add(String.join(" ", current));
    }
    List<MarkdownSegment> result = new ArrayList<>();
    for (String item : items) {
      if (!item.strip().isEmpty()) {
        result.add(seg.apply(item));
      }
    }
    return result;
  }

  private static List<MarkdownSegment> segmentsFromTable(
      List<String> lines, Function<String, MarkdownSegment> seg) {
    List<MarkdownSegment> results = new ArrayList<>();
    for (String line : lines) {
      if (Pattern.compile("^\\s*\\|[-:\\s|]+\\|\\s*$").matcher(line).find()) {
        continue; // separator row
      }
      String[] cells = line.strip().replaceAll("^\\|", "").replaceAll("\\|$", "").split("\\|");
      for (String cell : cells) {
        String c = cell.strip();
        if (!c.isEmpty()) {
          results.add(seg.apply(c));
        }
      }
    }
    return results;
  }

  private static List<String> splitSentences(String text) {
    List<String> sentences = new ArrayList<>();
    int prev = 0;
    Matcher m = SENT_END.matcher(text);
    while (m.find()) {
      String before = text.substring(prev, m.start());
      Matcher wm = WORD_AT_END.matcher(before);
      if (wm.find()) {
        String word = wm.group(1).toLowerCase();
        if (word.length() == 1 || ABBREVIATIONS.contains(word)) {
          continue;
        }
      }
      String sent = text.substring(prev, m.end()).strip();
      if (!sent.isEmpty()) {
        sentences.add(sent);
      }
      prev = m.end();
    }
    String remaining = text.substring(prev).strip();
    if (!remaining.isEmpty()) {
      sentences.add(remaining);
    }
    return sentences.isEmpty() ? List.of(text) : sentences;
  }

  private static List<String> splitLines(String text) {
    return List.of(text.split("\\R", -1));
  }
}
