package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.SeqSmith;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for Rust parity on Unicode byte offsets, code-point
 * ordering, range arithmetic, and the public locate/align APIs. Golden values
 * come from anchorit-rs.
 */
class RustByteOffsetParityTest {

  @Test
  void strictAndLooseSourceMapsUseUtf8ByteOffsets() {
    NormalizedText strict = TextNormalizer.strict("你好 世界! A");
    assertEquals("你好 世界 a", strict.text());
    assertArrayEquals(new long[] {0, 3, 6, 7, 10, 13, 15, 16}, strict.sourceMap());

    NormalizedText loose = TextNormalizer.loose("你好 世界! A");
    assertEquals("你好世界a", loose.text());
    assertArrayEquals(new long[] {0, 3, 7, 10, 15, 16}, loose.sourceMap());

    NormalizedText emoji = TextNormalizer.strict("A😀B");
    assertEquals("a b", emoji.text());
    assertArrayEquals(new long[] {0, 1, 5, 6}, emoji.sourceMap());

    NormalizedText decomposed = TextNormalizer.strict("Café ﬁle ² äb");
    assertEquals("cafe file 2 ab", decomposed.text());
    assertArrayEquals(
        new long[] {0, 1, 2, 3, 5, 6, 6, 9, 10, 11, 12, 14, 15, 18, 19},
        decomposed.sourceMap());

    NormalizedText looseDecomposed = TextNormalizer.loose("Café ﬁle ² äb");
    assertEquals("cafefile2ab", looseDecomposed.text());
    assertArrayEquals(
        new long[] {0, 1, 2, 3, 6, 6, 9, 10, 12, 15, 18, 19},
        looseDecomposed.sourceMap());
  }

  @Test
  void stripSpansUseUtf8ByteOffsets() {
    assertEquals(
        List.of(new Span(6, 9), new Span(10, 14)),
        TextNormalizer.stripSpans("你好<a>x</a>"));
    assertEquals(
        List.of(new Span(0, 1), new Span(7, 23)),
        TextNormalizer.stripSpans("[你好](https://x.org) 世界"));
  }

  @Test
  void markdownSegmentOffsetsAreUtf8Bytes() {
    assertEquals(
        List.of(
            new MarkdownSegment("你好世界。", null, 0, 15),
            new MarkdownSegment("第二段", null, 17, 26)),
        MarkdownSegments.parseMarkdownSegments("你好世界。\n\n第二段"));
    assertEquals(
        List.of(new MarkdownSegment("你好。再见。", 0, 20, 38)),
        MarkdownSegments.parseMarkdownSegments("A\n\n<!--page-->\n\n你好。再见。"));
  }

  @Test
  void stripperUsesByteOffsetsAndRustBboxParsing() {
    StrippedMarkdown stripped =
        Stripper.strip("<span data-location=\"selector:p\">你好</span> 世界");
    assertEquals("你好 世界", stripped.plainText());
    assertEquals(
        List.of(new ValidationSpan(0, 6, new SelectorLocation("p"))),
        stripped.validationMap());

    // Rust splits data-bbox by ',' only; multi-box "1,2,3,4;5,6,7,8" fails parsing.
    assertThrows(
        RuntimeException.class,
        () ->
            Stripper.strip(
                "<span data-bbox=\"1,2,3,4;5,6,7,8\" data-page=\"0\">x</span>"));
  }

  @Test
  void resolverUsesByteOffsetsAndCodePointOrdering() {
    Span span =
        Resolver.locateQuoteSpanWith("敏捷的棕色狐狸跳过了懒狗", "棕色狐狸跳过", 3, 0.5, 0.3);
    assertEquals(new Span(9, 27), span);
    assertTrue(
        Resolver.isQuoteGroundedWith("敏捷的棕色狐狸跳过了懒狗", "棕色狐狸跳过", 3, 0.3));

    String annotated =
        "<span data-location=\"selector:😀\">hello world</span>"
            + " <span data-location=\"selector:\">foo bar</span>";
    Map<String, List<Location>> resolved =
        Resolver.resolve(annotated, List.of("hello world foo bar"));
    assertEquals(
        List.of(new SelectorLocation(""), new SelectorLocation("😀")),
        resolved.get("hello world foo bar"));
  }

  @Test
  void alignmentEngineUsesByteOffsetsAndCodePointSorting() {
    TextUnit cjk = new TextUnit("你好 世界", new OffsetLocation(0, 13), 0);
    List<AlignedSpan> spans = AlignmentEngine.align("你好 世界", List.of(cjk), 0.5, 0.9);
    assertEquals(List.of(new AlignedSpan(cjk, 0, 13, 0, 0.0)), spans);
    assertEquals(
        "<span data-location=\"offset:0,13\">你好 世界</span>",
        Annotator.annotate("你好 世界", spans));

    TextUnit emoji = new TextUnit("A😀B", new OffsetLocation(0, 6), 0);
    List<AlignedSpan> emojiSpans = AlignmentEngine.align("A😀B", List.of(emoji), 0.5, 0.9);
    assertEquals(List.of(new AlignedSpan(emoji, 0, 6, 0, 0.0)), emojiSpans);

    Anchor anchor =
        new Anchor(
            "你好世界",
            0,
            List.of(new BBoxLocation(10, 10, 20, 60)));
    Map<Anchor, Span> aligned =
        AlignmentEngine.alignAnchors("你好世界", List.of(anchor), 0.5, 0.9);
    assertEquals(new Span(0, 12), aligned.get(anchor));
  }

  @Test
  void rangeOpsMatchesRustEdgeCases() {
    assertEquals(
        List.of(new Span(0, 2), new Span(5, 5)),
        RangeOps.union(List.of(new Span(5, 5)), List.of(new Span(0, 2))));
    assertEquals(
        List.of(new Span(0, 1), new Span(5, 2)),
        RangeOps.union(List.of(new Span(5, 2)), List.of(new Span(0, 1))));
    assertEquals(
        List.of(), RangeOps.subtract(List.of(new Span(5, 2)), List.of(new Span(0, 1))));
  }

  @Test
  void locationsParseLargeOffsets() {
    assertEquals(
        new OffsetLocation(3000000000L, 3000000001L),
        Locations.parse("offset:3000000000,3000000001"));
    assertThrows(IllegalArgumentException.class, () -> Locations.parse("offset:-1,2"));
  }

  @Test
  void locatorExposesPreparedAndMatchApiAndStrictJson() {
    String unitsJson =
        "[{\"text\":\"你好世界\",\"kind\":\"offset\",\"offset_start\":0,\"offset_end\":12,\"source_index\":0}]";
    Locator.Prepared prepared = Locator.prepareUnits(Locator.parseUnits(unitsJson));
    List<Locator.Match> matches = Locator.locate(prepared, "你好世界", "世界", true);
    assertEquals(
        List.of(new Locator.Match(new OffsetLocation(2, 4), 0, "你好世界", 2, 1.0)),
        matches);
    assertEquals(
        matches, Locator.locateWithCoverage(prepared, "你好世界", "世界", true, 0.5));

    String raw = Locator.locate(unitsJson, "你好世界", "世界", true, 0.5);
    assertEquals(
        "[{\"source_index\":0,\"score\":2,\"coverage\":1.0,\"text\":\"你好世界\","
            + "\"kind\":\"offset\",\"offset_start\":2,\"offset_end\":4}]",
        raw);

    assertThrows(IllegalArgumentException.class, () -> Locator.parseUnits("[] trailing"));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            Locator.parseUnits(
                "[{\"text\":\"a\",\"text\":\"b\",\"source_index\":0,"
                    + "\"kind\":\"selector\",\"selector\":\"x\"}]"));
    assertThrows(
        IllegalArgumentException.class,
        () -> Locator.locateMany("[]", "[{\"context\":\"a\",\"context\":\"b\"}]"));
    assertTrue(
        Locator.parseUnits(
                "[{\"text\":\"x\",\"kind\":\"offset\",\"offset_start\":3000000000,"
                    + "\"offset_end\":3000000001,\"source_index\":0}]")
            .get(0)
            .location()
            instanceof OffsetLocation o
            && o.start() == 3000000000L);

    // Library locate returns empty for empty units; FFI maps that to null (tested separately).
    assertEquals("[]", Locator.locate("[]", "x", "", false));
  }

  @Test
  void seqSmithMatchesRustValidationOrder() {
    // Rust validates matrix shape before sequence emptiness.
    assertThrows(
        IllegalArgumentException.class,
        () -> SeqSmith.localAlign(new byte[0], new byte[0], new int[0][0], -2, -2));
    // Rust validates top-k matrix before sequence emptiness too.
    assertThrows(
        IllegalArgumentException.class,
        () -> SeqSmith.topKUngappedLocalAlign(new byte[0], new byte[0], new int[0][0], 1, false, false));
    Alignment aln =
        SeqSmith.localAlign(
            SeqSmith.encode("the quick brown fox", TextNormalizer.ALIGN_ALPHABET_STRICT),
            SeqSmith.encode("a quick brown fox", TextNormalizer.ALIGN_ALPHABET_STRICT),
            TextNormalizer.SCORE_MATRIX_STRICT,
            -2,
            -2);
    assertEquals(16, aln.score());
  }
}
