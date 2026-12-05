package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Edge cases for AlignmentEngine. */
class AlignmentEngineEdgeTest {

  @Test
  void emptyUnitsReturnsEmpty() {
    List<AlignedSpan> spans =
        AlignmentEngine.align("hello world", List.of(), AlignOptions.defaults());
    assertTrue(spans.isEmpty());
  }

  @Test
  void emptyMarkdownReturnsEmpty() {
    List<TextUnit> units = List.of(new TextUnit("hello", new TimeLocation(0, 1000), 0));
    List<AlignedSpan> spans = AlignmentEngine.align("", units, AlignOptions.defaults());
    assertTrue(spans.isEmpty());
  }

  @Test
  void unrelatedTextReturnsEmpty() {
    List<TextUnit> units = List.of(new TextUnit("completely unrelated text", new TimeLocation(0, 1000), 0));
    List<AlignedSpan> spans =
        AlignmentEngine.align("the quick brown fox", units, AlignOptions.defaults());
    assertTrue(spans.isEmpty());
  }

  @Test
  void singleUnitAligns() {
    List<TextUnit> units = List.of(new TextUnit("hello world", new TimeLocation(0, 1000), 0));
    List<AlignedSpan> spans = AlignmentEngine.align("Hello world!", units, AlignOptions.defaults());
    assertEquals(1, spans.size());
    assertEquals(0, spans.get(0).start());
    assertTrue(spans.get(0).end() > 0);
  }

  @Test
  void duplicateAnchorsAreDeduplicated() {
    Anchor a = new Anchor("hello world", 0, new BBoxLocation(1, 1, 2, 2));
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors("Hello world", List.of(a, a), 0.5, 0.9);
    // set-like deduplication collapses identical anchors
    assertEquals(1, aln.size());
  }

  @Test
  void enforceOrderRejectsOutOfOrderAssignment() {
    List<TextUnit> units =
        List.of(
            new TextUnit("world", new TimeLocation(0, 1000), 0),
            new TextUnit("hello", new TimeLocation(1000, 2000), 1));
    // "world" (order 0) comes after "hello" (order 1) in the text -> order violation
    List<AlignedSpan> spans =
        AlignmentEngine.align("hello world", units, AlignOptions.defaults());
    // at most one of the two can be assigned consistently
    assertTrue(spans.size() <= 1);
  }
}
