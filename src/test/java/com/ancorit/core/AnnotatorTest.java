package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Annotator: nested spans and math-block edge snapping (cross-checked with anchorite). */
class AnnotatorTest {

  @Test
  void nestedSpans() {
    Anchor outer = new Anchor("hello world", 0, List.of(new BBoxLocation(10, 10, 20, 200)));
    Anchor inner = new Anchor("world", 0, List.of(new BBoxLocation(15, 60, 25, 100)));
    Map<Anchor, Span> aln = new LinkedHashMap<>();
    aln.put(outer, new Span(0, 11));
    aln.put(inner, new Span(6, 11));
    String out = Annotator.annotate("Hello world", aln);
    assertEquals(
        "<span data-bbox=\"10,10,20,200\" data-page=\"0\">Hello "
            + "<span data-bbox=\"15,60,25,100\" data-page=\"0\">world</span></span>",
        out);
  }

  @Test
  void mathBlockSnapping() {
    Anchor a = new Anchor("start x", 0, List.of(new BBoxLocation(10, 10, 20, 100)));
    Map<Anchor, Span> aln = Map.of(a, new Span(0, 7));
    String out = Annotator.annotate("start $x^2$ end", aln);
    assertEquals(
        "<span data-bbox=\"10,10,20,100\" data-page=\"0\">start $x^2$</span> end", out);
  }

  @Test
  void emptySpanIsSkipped() {
    Anchor a = new Anchor("x", 0, List.of(new BBoxLocation(1, 1, 2, 2)));
    Map<Anchor, Span> aln = Map.of(a, new Span(3, 3));
    assertEquals("text", Annotator.annotate("text", aln));
  }

  @Test
  void adjacentSpans() {
    Anchor a1 = new Anchor("hello", 0, List.of(new BBoxLocation(1, 1, 2, 2)));
    Anchor a2 = new Anchor("world", 0, List.of(new BBoxLocation(3, 3, 4, 4)));
    Map<Anchor, Span> aln = new LinkedHashMap<>();
    aln.put(a1, new Span(0, 5));
    aln.put(a2, new Span(6, 11));
    String out = Annotator.annotate("hello world", aln);
    assertEquals(
        "<span data-bbox=\"1,1,2,2\" data-page=\"0\">hello</span> "
            + "<span data-bbox=\"3,3,4,4\" data-page=\"0\">world</span>",
        out);
  }
}
