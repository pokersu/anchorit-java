package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.Ancorit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Layer-5 tests: annotate/strip/resolve, cross-checked against anchorite 0.5.2. */
class ResolverTest {

  private static final String MD = "# Observations of a Nebula\n\n*Edwin Hubble*, 1929";

  private static Anchor a1() {
    return new Anchor("Observations of a Nebula", 0, List.of(new BBoxLocation(52, 120, 68, 880)));
  }

  private static Anchor a2() {
    return new Anchor("Edwin Hubble", 0, List.of(new BBoxLocation(80, 340, 92, 660)));
  }

  @Test
  void annotateMatchesAnchorite() {
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors(MD, List.of(a1(), a2()), 0.5, 0.9);
    String annotated = Annotator.annotate(MD, aln);
    assertEquals(
        "# <span data-bbox=\"52,120,68,880\" data-page=\"0\">Observations of a Nebula</span>\n\n"
            + "*<span data-bbox=\"80,340,92,660\" data-page=\"0\">Edwin Hubble</span>*, 1929",
        annotated);
  }

  @Test
  void nestedSpansDeduplicatedByNewCoverage() {
    // "world" is fully covered by "hello world" -> rejected by the 90% new-coverage gate
    Anchor full = new Anchor("hello world", 0, List.of(new BBoxLocation(10, 10, 20, 200)));
    Anchor sub = new Anchor("world", 0, List.of(new BBoxLocation(15, 60, 25, 100)));
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors("Hello world", List.of(full, sub), 0.5, 0.9);
    assertEquals(1, aln.size());
    assertEquals(new Span(0, 11), aln.get(full));
  }

  @Test
  void stripRoundtrip() {
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors(MD, List.of(a1(), a2()), 0.5, 0.9);
    String annotated = Annotator.annotate(MD, aln);
    StrippedMarkdown stripped = Stripper.strip(annotated);
    assertEquals(MD, stripped.plainText());
    assertEquals(2, stripped.validationMap().size());
    assertEquals(new BBoxLocation(52, 120, 68, 880), stripped.validationMap().get(0).location());
  }

  @Test
  void resolveLongQuote() {
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors(MD, List.of(a1(), a2()), 0.5, 0.9);
    String annotated = Annotator.annotate(MD, aln);
    Map<String, List<Location>> res = Resolver.resolve(annotated, List.of("Observations of a Nebula"));
    assertEquals(List.of(new BBoxLocation(52, 120, 68, 880)), res.get("Observations of a Nebula"));
  }

  @Test
  void shortQuoteBelowMinScoreResolvesEmpty() {
    // "Edwin Hubble" normalizes to 12 chars < MIN_SCORE=15 -> empty
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors(MD, List.of(a1(), a2()), 0.5, 0.9);
    String annotated = Annotator.annotate(MD, aln);
    Map<String, List<Location>> res = Resolver.resolve(annotated, List.of("Edwin Hubble"));
    assertEquals(List.of(), res.get("Edwin Hubble"));
  }

  @Test
  void isQuoteGroundedShortIsFalse() {
    assertFalse(Resolver.isQuoteGrounded(MD, "Edwin Hubble"));
  }

  @Test
  void locateQuoteSpanShortIsNull() {
    assertNull(Resolver.locateQuoteSpan(MD, "Edwin Hubble"));
  }

  @Test
  void resolveQuote() {
    List<SpanAnchor> spans =
        List.of(
            new SpanAnchor(new Span(0, 25), 0, new BBoxLocation(10, 10, 20, 20)),
            new SpanAnchor(new Span(25, 44), 1, new BBoxLocation(30, 30, 40, 40)));
    List<Location> locs = Resolver.resolveQuote("quick brown fox jumps", spans, "quick brown fox");
    assertEquals(List.of(new BBoxLocation(10, 10, 20, 20)), locs);
  }

  @Test
  void generalizedAnnotateUsesDataLocation() {
    List<TextUnit> units = List.of(new TextUnit("hello world", new TimeLocation(1000, 2000), 0));
    String annotated = Ancorit.annotate("Hello world!", units);
    assertTrue(annotated.contains("data-location=\"time:1000,2000\""));
  }

  @Test
  void cjkQuoteGrounded() {
    assertTrue(Resolver.isQuoteGroundedWith("敏捷的棕色狐狸跳过了懒狗", "棕色狐狸跳过", 3, 0.3));
  }
}
