package com.ancorit.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parse Markdown into fine-grained segments — the Java port of anchorit-rs
 * {@code markdown.rs} (which itself mirrors anchorite's {@code md_segments.py}).
 *
 * <p>Regexes, splitting, trimming and offset conventions are kept 1:1 with the
 * Rust implementation (including Rust's {@code str::lines}/{@code str::trim}/
 * {@code $} behaviour).
 */
public final class MarkdownSegments {

  private static final String SUPERSCRIPT_DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹";

  private static final Set<String> ABBREVIATIONS =
      Set.of(
          "al", "fig", "figs", "eq", "eqs", "vs", "etc", "dr", "mr", "mrs", "ms", "prof",
          "inc", "ltd", "co", "jr", "sr", "jan", "feb", "mar", "apr", "jun", "jul", "aug",
          "sep", "oct", "nov", "dec", "vol", "no", "pp", "p", "ed", "eds", "ref", "refs",
          "approx", "dept", "est", "max", "min", "cf", "viz");

  private static final int U = Pattern.UNICODE_CHARACTER_CLASS;

  private static final Pattern SENT_END =
      Pattern.compile(
          "[.!?]["
              + SUPERSCRIPT_DIGITS
              + "]*(?:\\s+\\d[\\d,\\-]*)?\\s+([A-Z])",
          U);

  private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
  private static final Pattern PAGE_MARKER = Pattern.compile("<!--page-->");
  private static final Pattern LIST_ITEM = Pattern.compile("^(\\s{0,3}(?:[-*+]|\\d+[.)]) )", U);
  private static final Pattern SUPER_PREFIX = Pattern.compile("^[" + SUPERSCRIPT_DIGITS + "]");
  private static final Pattern WORD_AT_END =
      Pattern.compile("([a-zA-Z]+)[" + SUPERSCRIPT_DIGITS + "0-9,\\-]*\\z", U);
  private static final Pattern TABLE_SEP = Pattern.compile("^\\s*\\|[-:\\s|]+\\|\\s*\\z", U);

  private MarkdownSegments() {}

  private interface SegmentFactory {
    MarkdownSegment make(String text);
  }

  /** Rust {@code str::lines}: split on {@code \n} or {@code \r\n}; drop a trailing terminator. */
  private static List<String> rustLines(String text) {
    List<String> lines = new ArrayList<>();
    int n = text.length();
    int start = 0;
    while (start < n) {
      int nl = text.indexOf('\n', start);
      if (nl < 0) {
        lines.add(text.substring(start));
        break;
      }
      int end = nl;
      if (end > start && text.charAt(end - 1) == '\r') {
        end--;
      }
      lines.add(text.substring(start, end));
      start = nl + 1;
    }
    return lines;
  }

  /** Rust {@code str::trim_start_matches('>')}. */
  private static String trimStartMatchesGt(String s) {
    int i = 0;
    while (i < s.length() && s.charAt(i) == '>') {
      i++;
    }
    return s.substring(i);
  }

  /** Rust {@code str::trim().trim_matches('|')}. */
  private static String trimPipes(String s) {
    String t = TextNormalizer.rustTrim(s);
    int l = 0;
    int r = t.length();
    while (l < r && t.charAt(l) == '|') {
      l++;
    }
    while (r > l && t.charAt(r - 1) == '|') {
      r--;
    }
    return t.substring(l, r);
  }

  private static List<String> splitSentences(String text) {
    List<String> sentences = new ArrayList<>();
    int prev = 0;
    Matcher m = SENT_END.matcher(text);
    while (m.find()) {
      int upperStart = m.start(1); // look-ahead position (uppercase not consumed)
      String before = text.substring(prev, m.start());
      Matcher wm = WORD_AT_END.matcher(before);
      if (wm.find()) {
        String word = wm.group(1).toLowerCase(java.util.Locale.ROOT);
        if (word.length() == 1 || ABBREVIATIONS.contains(word)) {
          continue;
        }
      }
      String sent = TextNormalizer.rustTrim(text.substring(prev, upperStart));
      if (!sent.isEmpty()) {
        sentences.add(sent);
      }
      prev = upperStart;
    }
    String remaining = TextNormalizer.rustTrim(text.substring(prev));
    if (!remaining.isEmpty()) {
      sentences.add(remaining);
    }
    if (sentences.isEmpty()) {
      sentences.add(text);
    }
    return sentences;
  }

  private static List<MarkdownSegment> segmentsFromBlock(
      String blockText, Integer page, long mdStart, long mdEnd) {
    String text = TextNormalizer.rustTrim(blockText);
    if (text.isEmpty()) {
      return List.of();
    }
    SegmentFactory seg =
        t -> new MarkdownSegment(TextNormalizer.rustTrim(t), page, mdStart, mdEnd);

    List<String> lines = rustLines(text);
    List<String> nonEmpty = new ArrayList<>();
    for (String line : lines) {
      if (!TextNormalizer.rustTrim(line).isEmpty()) {
        nonEmpty.add(line);
      }
    }
    int superCount = 0;
    for (String line : nonEmpty) {
      if (SUPER_PREFIX.matcher(TextNormalizer.rustTrim(line)).find()) {
        superCount++;
      }
    }
    boolean isAffiliation = nonEmpty.size() > 1 && superCount * 2 >= nonEmpty.size();

    List<MarkdownSegment> out = new ArrayList<>();
    if (text.startsWith("#")) {
      out.add(seg.make(lines.get(0)));
      List<String> restLines = new ArrayList<>(lines.subList(1, lines.size()));
      String rest = TextNormalizer.rustTrim(String.join("\n", restLines));
      if (!rest.isEmpty()) {
        out.addAll(segmentsFromBlock(rest, page, mdStart, mdEnd));
      }
    } else if (text.startsWith(">")) {
      for (String raw : rustLines(text)) {
        String stripped = TextNormalizer.rustTrimStart(trimStartMatchesGt(raw));
        if (stripped.isEmpty()) {
          continue;
        }
        if (LIST_ITEM.matcher(stripped).find()) {
          out.add(seg.make(stripped));
        } else {
          for (String s : splitSentences(stripped)) {
            out.add(seg.make(s));
          }
        }
      }
    } else if (LIST_ITEM.matcher(lines.get(0)).find()) {
      List<String> items = new ArrayList<>();
      List<String> current = new ArrayList<>();
      for (String line : lines) {
        if (LIST_ITEM.matcher(line).find()) {
          if (!current.isEmpty()) {
            items.add(String.join(" ", current));
          }
          current = new ArrayList<>();
          current.add(line);
        } else if (!TextNormalizer.rustTrim(line).isEmpty()) {
          current.add(TextNormalizer.rustTrim(line));
        }
      }
      if (!current.isEmpty()) {
        items.add(String.join(" ", current));
      }
      for (String item : items) {
        if (!TextNormalizer.rustTrim(item).isEmpty()) {
          out.add(seg.make(item));
        }
      }
    } else if (isAffiliation) {
      for (String line : nonEmpty) {
        out.add(seg.make(line));
      }
    } else if (lines.get(0).contains("|")) {
      for (String line : lines) {
        if (TABLE_SEP.matcher(line).find()) {
          continue;
        }
        String inner = trimPipes(line);
        if (inner.isEmpty()) {
          continue;
        }
        for (String cell : inner.split("\\|", -1)) {
          String c = TextNormalizer.rustTrim(cell);
          if (!c.isEmpty()) {
            out.add(seg.make(c));
          }
        }
      }
    } else {
      for (String s : splitSentences(text)) {
        out.add(seg.make(s));
      }
    }
    return out;
  }

  /** Parse Markdown into fine-grained segments (Rust {@code parse_markdown_segments}). */
  public static List<MarkdownSegment> parseMarkdownSegments(String markdown) {
    String normalized = markdown.replace("<!--page-->", "\n\n<!--page-->\n\n");
    boolean hasMarkers = PAGE_MARKER.matcher(normalized).find();

    List<MarkdownSegment> segments = new ArrayList<>();
    int markerPage = -1;
    long blockStart = 0;

    String[] blocks = normalized.split("\n\n", -1);
    for (String block : blocks) {
      long mdStart = blockStart;
      long mdEnd = mdStart + Utf8.byteLength(block);
      blockStart = mdEnd + 2; // "\n\n"

      Matcher pm = PAGE_MARKER.matcher(block);
      while (pm.find()) {
        markerPage++;
      }

      Integer page;
      if (hasMarkers) {
        if (markerPage < 0) {
          continue;
        }
        page = markerPage;
      } else {
        page = null;
      }

      String text = TextNormalizer.rustTrim(COMMENT.matcher(block).replaceAll(""));
      segments.addAll(segmentsFromBlock(text, page, mdStart, mdEnd));
    }
    return segments;
  }
}
