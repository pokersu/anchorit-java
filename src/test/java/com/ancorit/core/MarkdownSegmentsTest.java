package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Layer-6 tests: markdown tools, cross-checked against anchorite 0.5.2. */
class MarkdownSegmentsTest {

  @Test
  void renumberMarkers() {
    List<String> out =
        Markdown.renumberMarkers(List.of("See <!--table-->. And <!--figure--> and <!--table-->."));
    assertEquals(List.of("See <!--table: 1-->. And <!--figure: 1--> and <!--table: 2-->."), out);
  }

  @Test
  void parseSentences() {
    List<MarkdownSegment> segs =
        MarkdownSegments.parseMarkdownSegments("First sentence. Second sentence!\n\nThird sentence here.");
    assertEquals(3, segs.size());
    assertEquals("First sentence.", segs.get(0).text());
    assertEquals("Second sentence!", segs.get(1).text());
    assertEquals("Third sentence here.", segs.get(2).text());
    assertEquals(new MarkdownSegment("First sentence.", null, 0, 32), segs.get(0));
  }

  @Test
  void parseHeading() {
    List<MarkdownSegment> segs =
        MarkdownSegments.parseMarkdownSegments("# Heading text\n\nBody paragraph one.");
    assertEquals("# Heading text", segs.get(0).text());
    assertEquals("Body paragraph one.", segs.get(1).text());
    assertEquals(new MarkdownSegment("# Heading text", null, 0, 14), segs.get(0));
  }

  @Test
  void parsePageMarkers() {
    List<MarkdownSegment> segs =
        MarkdownSegments.parseMarkdownSegments(
            "Dropped content\n\n<!--page-->\n\nPage one text.\n\n<!--page-->\n\nPage two text.");
    assertEquals(2, segs.size());
    assertEquals("Page one text.", segs.get(0).text());
    assertEquals(0, segs.get(0).page());
    assertEquals("Page two text.", segs.get(1).text());
    assertEquals(1, segs.get(1).page());
    assertEquals(new MarkdownSegment("Page one text.", 0, 30, 44), segs.get(0));
  }

  @Test
  void parseList() {
    List<MarkdownSegment> segs =
        MarkdownSegments.parseMarkdownSegments("- item one\n- item two\n  continued");
    assertEquals("- item one", segs.get(0).text());
    assertEquals("- item two continued", segs.get(1).text());
  }
}
