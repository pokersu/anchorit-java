package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RangeOpsTest {

  @Test
  void subtract() {
    assertEquals(
        List.of(new Span(0, 3), new Span(7, 10)),
        RangeOps.subtract(List.of(new Span(0, 10)), List.of(new Span(3, 7))));
  }

  @Test
  void unionMergesAdjacent() {
    assertEquals(
        List.of(new Span(0, 5)),
        RangeOps.union(List.of(new Span(0, 3)), List.of(new Span(3, 5))));
  }

  @Test
  void intersect() {
    assertEquals(
        List.of(new Span(3, 5)),
        RangeOps.intersect(List.of(new Span(0, 5)), List.of(new Span(3, 8))));
  }

  @Test
  void inRangeIsHalfOpen() {
    assertTrue(RangeOps.inRange(5, new Span(0, 10)));
    assertTrue(RangeOps.inRange(0, new Span(0, 10)));
    assertFalse(RangeOps.inRange(10, new Span(0, 10)));
  }

  @Test
  void overlapsIsHalfOpen() {
    assertTrue(RangeOps.overlaps(new Span(0, 5), new Span(3, 8)));
    assertFalse(RangeOps.overlaps(new Span(0, 5), new Span(5, 8)));
  }

  @Test
  void contained() {
    assertTrue(RangeOps.contained(new Span(2, 4), new Span(0, 10)));
    assertFalse(RangeOps.contained(new Span(0, 10), new Span(2, 4)));
  }
}
