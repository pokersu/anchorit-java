package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Layer-4 tests: full iterative align, cross-checked against anchorite 0.5.2's {@code align}. */
class AlignmentEngineTest {

  @Test
  void simpleAlign() {
    Anchor a1 = new Anchor("hello world", 0, List.of(new BBoxLocation(10, 10, 20, 200)));
    Anchor a2 = new Anchor("goodbye", 0, List.of(new BBoxLocation(30, 10, 40, 200)));
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors("Hello world. Goodbye.", List.of(a1, a2), 0.5, 0.9);
    assertEquals(new Span(0, 11), aln.get(a1));
    assertEquals(new Span(13, 20), aln.get(a2));
  }

  @Test
  void ambiguousRejectedInFirstPassAcceptedInGappedSecondPass() {
    // anchorite behavior: uniqueness rejects "the" in the ungapped pass (two
    // equal HSPs), but the gapped second pass has no top-2 and accepts it.
    Anchor a = new Anchor("the", 0, List.of(new BBoxLocation(10, 10, 20, 30)));
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors("the cat and the dog", List.of(a), 0.5, 0.9);
    assertEquals(new Span(12, 15), aln.get(a));
  }

  @Test
  void pageFragmentation() {
    Anchor a0 = new Anchor("hello", 0, List.of(new BBoxLocation(10, 10, 20, 60)));
    Anchor a1 = new Anchor("world", 1, List.of(new BBoxLocation(10, 10, 20, 60)));
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors("Hello <!--page--> World", List.of(a0, a1), 0.5, 0.9);
    assertEquals(new Span(0, 5), aln.get(a0));
    assertEquals(new Span(18, 23), aln.get(a1));
  }

  @Test
  void gappedAlignmentSkipsInsertedWords() {
    // LLM inserted "M31"; gapped alignment spans it.
    Anchor a = new Anchor("the spiral nebula was observed", 0, List.of(new BBoxLocation(10, 10, 20, 300)));
    Map<Anchor, Span> aln =
        AlignmentEngine.alignAnchors(
            "The spiral nebula M31 was observed carefully.", List.of(a), 0.5, 0.9);
    assertEquals(new Span(0, 34), aln.get(a));
  }

  @Test
  void generalizedAlignStillWorks() {
    List<TextUnit> units =
        List.of(
            new TextUnit("welcome to the meeting", new TimeLocation(0, 2500), 0),
            new TextUnit("today we discuss the roadmap", new TimeLocation(2500, 5000), 1));
    List<AlignedSpan> spans =
        AlignmentEngine.align(
            "Welcome to the meeting. Today we discuss the roadmap.", units, 0.5, 0.9);
    assertEquals(2, spans.size());
    assertTrue(spans.stream().allMatch(s -> s.end() > s.start()));
  }

  @Test
  void cjkAlign() {
    Anchor a = new Anchor("你好世界", 0, List.of(new BBoxLocation(10, 10, 20, 60)));
    Map<Anchor, Span> aln = AlignmentEngine.alignAnchors("你好世界", List.of(a), 0.5, 0.9);
    assertEquals(new Span(0, 12), aln.get(a));
  }
}
