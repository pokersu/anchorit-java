package com.ancorit.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Injects coordinate spans into Markdown — the Java port of Rust
 * {@code annotate::annotate}, including math-block edge snapping and the exact
 * insertion ordering that handles nested/overlapping spans.
 *
 * <p>All span positions are UTF-8 byte offsets, like the Rust implementation.
 */
public final class Annotator {

  private static final Pattern MATH =
      Pattern.compile("(\\$\\$.*?\\$\\$|\\$[^$]+?\\$)", Pattern.DOTALL);

  private Annotator() {}

  /** anchorite-compatible entry point: {@code Map<Anchor, Span>} -> {@code data-bbox}/{@code data-page}. */
  public static String annotate(String markdown, Map<Anchor, Span> alignment) {
    List<TagSpan> spans = new ArrayList<>();
    int i = 0;
    for (Map.Entry<Anchor, Span> e : alignment.entrySet()) {
      Anchor a = e.getKey();
      StringBuilder box = new StringBuilder();
      for (Location loc : a.boxes()) {
        if (loc instanceof BBoxLocation b) {
          if (box.length() > 0) {
            box.append(';');
          }
          box.append(b.top()).append(',').append(b.left()).append(',').append(b.bottom())
              .append(',').append(b.right());
        }
      }
      spans.add(new TagSpan(e.getValue().start(), e.getValue().end(), box.toString(), a.page(), i++));
    }
    return annotateCore(markdown, spans, true);
  }

  /** Generalized entry point: {@code data-location}. */
  public static String annotate(String text, List<AlignedSpan> spans) {
    List<TagSpan> tags = new ArrayList<>();
    int i = 0;
    for (AlignedSpan s : spans) {
      tags.add(new TagSpan(s.start(), s.end(), Locations.encode(s.unit().location()),
          s.unit().sourceIndex(), i++));
    }
    return annotateCore(text, tags, false);
  }

  private record TagSpan(long start, long end, String locationStr, int page, int index) {}

  private record Insertion(long position, boolean isClosing, long length, int index, String tag) {}

  private static String annotateCore(String text, List<TagSpan> spans, boolean bboxMode) {
    long[] byteAt = Utf8.byteOffsets(text);
    List<Span> mathRanges = new ArrayList<>();
    Matcher m = MATH.matcher(text);
    while (m.find()) {
      mathRanges.add(new Span(byteAt[m.start()], byteAt[m.end()]));
    }

    List<Insertion> insertions = new ArrayList<>();
    for (TagSpan s : spans) {
      if (s.start() == s.end()) {
        continue;
      }
      long start = s.start();
      long end = s.end();
      for (Span mathRange : mathRanges) {
        if (Math.max(start, mathRange.start()) < Math.min(end, mathRange.end())) {
          start = Math.min(start, mathRange.start());
          end = Math.max(end, mathRange.end());
          break;
        }
      }
      String startTag;
      if (bboxMode) {
        startTag = "<span data-bbox=\"" + s.locationStr() + "\" data-page=\"" + s.page() + "\">";
      } else {
        startTag = "<span data-location=\"" + s.locationStr() + "\">";
      }
      insertions.add(new Insertion(start, false, end - start, s.index(), startTag));
      insertions.add(new Insertion(end, true, end - start, s.index(), "</span>"));
    }

    insertions.sort((x, y) -> compareInsertion(y, x));

    long extra = 0;
    for (Insertion ins : insertions) {
      extra += ins.tag().length();
    }
    StringBuilder sb = new StringBuilder(text.length() + (int) Math.min(Integer.MAX_VALUE - 8, extra));
    int cursor = 0;
    for (Insertion ins : insertions) {
      int pos = Utf8.charIndexAtByteOffset(text, ins.position());
      sb.append(text, cursor, pos);
      sb.append(ins.tag());
      cursor = pos;
    }
    sb.append(text, cursor, text.length());
    return sb.toString();
  }

  /** Order in which insertions were applied by the old reverse-position loop. */
  private static int compareInsertion(Insertion x, Insertion y) {
    int c = Long.compare(y.position(), x.position());
    if (c != 0) {
      return c;
    }
    c = Boolean.compare(x.isClosing(), y.isClosing());
    if (c != 0) {
      return c;
    }
    c =
        x.isClosing()
            ? Long.compare(y.length(), x.length())
            : Long.compare(x.length(), y.length());
    if (c != 0) {
      return c;
    }
    return x.isClosing() ? Integer.compare(x.index(), y.index()) : Integer.compare(y.index(), x.index());
  }
}
