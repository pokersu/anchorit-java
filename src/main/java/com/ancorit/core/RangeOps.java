package com.ancorit.core;

import com.google.common.collect.Range;
import com.google.common.collect.RangeSet;
import com.google.common.collect.TreeRangeSet;
import java.util.ArrayList;
import java.util.List;

/**
 * Integer interval arithmetic — the Java port of anchorite's {@code range_ops.py}
 * (union, intersection, subtraction, containment), backed by Guava {@link RangeSet}.
 */
public final class RangeOps {

  private RangeOps() {}

  public static List<Span> subtract(List<Span> a, List<Span> b) {
    RangeSet<Integer> result = toSet(a);
    result.removeAll(toSet(b));
    return toSpans(result);
  }

  public static List<Span> union(List<Span> a, List<Span> b) {
    RangeSet<Integer> result = toSet(a);
    result.addAll(toSet(b));
    return toSpans(result);
  }

  public static List<Span> intersect(List<Span> a, List<Span> b) {
    RangeSet<Integer> result = toSet(a);
    result.removeAll(toSet(b).complement());
    return toSpans(result);
  }

  public static boolean inRange(int val, Span testRange) {
    return testRange.start() <= val && val < testRange.end();
  }

  public static boolean overlaps(Span r1, Span r2) {
    return r1.start() < r2.end() && r1.end() > r2.start();
  }

  public static boolean contained(Span r1, Span r2) {
    return r1.start() >= r2.start() && r1.end() <= r2.end();
  }

  private static RangeSet<Integer> toSet(List<Span> spans) {
    RangeSet<Integer> set = TreeRangeSet.create();
    for (Span s : spans) {
      set.add(Range.closedOpen(s.start(), s.end()));
    }
    return set;
  }

  private static List<Span> toSpans(RangeSet<Integer> set) {
    List<Span> out = new ArrayList<>();
    for (Range<Integer> r : set.asRanges()) {
      out.add(new Span(r.lowerEndpoint(), r.upperEndpoint()));
    }
    return out;
  }
}
