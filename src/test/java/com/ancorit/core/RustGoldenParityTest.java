package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Golden parity tests for the pure-Java Resolver and MarkdownSegments against
 * outputs produced by anchorit-rs ({@code resolve.rs} / {@code markdown.rs}).
 */
class RustGoldenParityTest {

  @Test
  void markdownSegmentsComplexGolden() {
    String md =
        "# Heading #1\n\n> quote line one. Second sentence!\n> - list in quote\n\n- item one\n  continued\n- item two\n\n1. numbered\n2. second\n\nFirst sentence. Dr. Smith went home. Second one! Third?\n\n| a | b |\n|---|---|\n| c | d |\n\n<sup>1</sup>\n<sup>2</sup>\nAffiliated.\n\n<!--page-->\nPage two text with <!--table--> marker.\n\n## Second heading\nBody text with [link](https://example.com) inside.\n\n<!--page-->\nPage three text.";
    List<MarkdownSegment> segs = MarkdownSegments.parseMarkdownSegments(md);
    assertEquals(
        List.of(
            new MarkdownSegment("Page two text with  marker.", 0, 268, 308),
            new MarkdownSegment("## Second heading", 0, 310, 378),
            new MarkdownSegment("Body text with [link](https://example.com) inside.", 0, 310, 378),
            new MarkdownSegment("Page three text.", 1, 395, 412)),
        segs);
  }

  @Test
  void resolveMixedScriptGolden() {
    String annotated =
        "<span data-location=\"selector:p:nth-child(2)\">敏捷的棕色狐狸跳过了懒狗并且这件事情真的非常有趣</span> "
            + "<span data-location=\"time:100,200\">the quick brown fox</span> and "
            + "<span data-location=\"offset:3,8\">jumps over the lazy dog</span>";
    List<String> quotes =
        List.of(
            "敏捷的棕色狐狸跳过了懒狗",
            "quick brown fox",
            "the quick brown fox jumps over the lazy dog",
            "jumps over the lazy dog",
            "棕色狐狸跳过",
            "");
    Map<String, List<Location>> res = Resolver.resolve(annotated, quotes);
    assertEquals(List.of(), res.get("敏捷的棕色狐狸跳过了懒狗"));
    assertEquals(List.of(new TimeLocation(100, 200)), res.get("quick brown fox"));
    assertEquals(
        List.of(new OffsetLocation(3, 8), new TimeLocation(100, 200)),
        res.get("the quick brown fox jumps over the lazy dog"));
    assertEquals(List.of(new OffsetLocation(3, 8)), res.get("jumps over the lazy dog"));
    assertEquals(List.of(), res.get("棕色狐狸跳过"));
    assertEquals(List.of(), res.get(""));
  }

  @Test
  void groundedAndLocateSpanGolden() {
    String text = "The quick brown fox jumps over the lazy dog 敏捷的棕色狐狸跳过了懒狗";
    assertTrue(Resolver.isQuoteGrounded(text, "quick brown fox jumps"));
    assertFalse(Resolver.isQuoteGrounded(text, "Edwin Hubble"));
    assertFalse(Resolver.isQuoteGrounded(text, "棕色狐狸跳过"));
    assertFalse(Resolver.isQuoteGrounded(text, "敏捷的棕色狐狸跳过了懒狗"));
    assertEquals(
        new Span(4, 19),
        Resolver.locateQuoteSpan("The quick brown fox jumps over the lazy dog", "quick brown fox"));

    List<SpanAnchor> spans =
        List.of(
            new SpanAnchor(new Span(0, 25), 0, new BBoxLocation(10, 10, 20, 20)),
            new SpanAnchor(new Span(25, 44), 1, new BBoxLocation(30, 30, 40, 40)));
    assertEquals(
        List.of(new BBoxLocation(10, 10, 20, 20)),
        Resolver.resolveQuote("quick brown fox jumps", spans, "quick brown fox"));
  }
}
