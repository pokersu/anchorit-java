package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Edge cases for RangeOps. */
class RangeOpsEdgeTest {

  @Test
  void subtractEmptyIsIdentity() {
    assertEquals(List.of(new Span(0, 10)), RangeOps.subtract(List.of(new Span(0, 10)), List.of()));
  }

  @Test
  void subtractProducesTwoPieces() {
    assertEquals(
        List.of(new Span(0, 2), new Span(8, 10)),
        RangeOps.subtract(List.of(new Span(0, 10)), List.of(new Span(2, 8))));
  }

  @Test
  void unionOverlappingAndNested() {
    assertEquals(List.of(new Span(0, 10)), RangeOps.union(List.of(new Span(0, 5)), List.of(new Span(3, 10))));
    assertEquals(List.of(new Span(0, 10)), RangeOps.union(List.of(new Span(0, 10)), List.of(new Span(2, 5))));
  }

  @Test
  void unionDisjointKeepsBoth() {
    assertEquals(
        List.of(new Span(0, 3), new Span(5, 8)),
        RangeOps.union(List.of(new Span(0, 3)), List.of(new Span(5, 8))));
  }

  @Test
  void intersectEmptyWhenDisjoint() {
    assertEquals(List.of(), RangeOps.intersect(List.of(new Span(0, 5)), List.of(new Span(6, 8))));
  }

  @Test
  void intersectTouchingIsEmpty() {
    assertEquals(List.of(), RangeOps.intersect(List.of(new Span(0, 5)), List.of(new Span(5, 8))));
  }

  @Test
  void subtractMultipleRanges() {
    assertEquals(
        List.of(new Span(0, 2), new Span(5, 6)),
        RangeOps.subtract(List.of(new Span(0, 10)), List.of(new Span(2, 5), new Span(6, 10))));
  }

  @Test
  void inRangeBoundaries() {
    assertTrue(RangeOps.inRange(0, new Span(0, 5)));
    assertTrue(RangeOps.inRange(4, new Span(0, 5)));
    assertFalse(RangeOps.inRange(5, new Span(0, 5)));
    assertFalse(RangeOps.inRange(-1, new Span(0, 5)));
  }

  @Test
  void overlapsBoundaries() {
    assertTrue(RangeOps.overlaps(new Span(0, 5), new Span(4, 8)));
    assertFalse(RangeOps.overlaps(new Span(0, 5), new Span(5, 8)));
    assertFalse(RangeOps.overlaps(new Span(0, 5), new Span(6, 8)));
  }

  @Test
  void containedEdgeCases() {
    assertTrue(RangeOps.contained(new Span(0, 5), new Span(0, 5)));
    assertTrue(RangeOps.contained(new Span(2, 4), new Span(0, 5)));
    assertFalse(RangeOps.contained(new Span(0, 6), new Span(0, 5)));
  }
}
