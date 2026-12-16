package com.ancorit.core;

import java.util.ArrayList;
import java.util.List;

/** Integer interval arithmetic — the 1:1 port of Rust {@code range_ops.rs}. */
public final class RangeOps {

  private RangeOps() {}

  /** Rust {@code merge}: sort by {@code (start, end)}, then merge overlapping/adjacent spans. */
  private static List<Span> merge(List<Span> spans) {
    List<Span> sorted = new ArrayList<>(spans);
    sorted.sort(Span::compareTo);
    List<Span> merged = new ArrayList<>();
    for (Span s : sorted) {
      if (!merged.isEmpty()) {
        Span last = merged.get(merged.size() - 1);
        if (last.end() >= s.start()) {
          long end = Math.max(last.end(), s.end());
          if (end != last.end()) {
            merged.set(merged.size() - 1, new Span(last.start(), end));
          }
          continue;
        }
      }
      merged.add(s);
    }
    return merged;
  }

  /** Set difference A - B. */
  public static List<Span> subtract(List<Span> a, List<Span> b) {
    List<Span> bMerged = merge(b);
    List<Span> out = new ArrayList<>();
    for (Span s : a) {
      long cur = s.start();
      for (Span bspan : bMerged) {
        if (bspan.end() <= cur) {
          continue;
        }
        if (bspan.start() >= s.end()) {
          break;
        }
        long bs = Math.max(bspan.start(), cur);
        long be = Math.min(bspan.end(), s.end());
        if (bs > cur) {
          out.add(new Span(cur, bs));
        }
        cur = be;
        if (cur >= s.end()) {
          break;
        }
      }
      if (cur < s.end()) {
        out.add(new Span(cur, s.end()));
      }
    }
    return out;
  }

  /** Union A | B (overlapping or adjacent ranges merged). */
  public static List<Span> union(List<Span> a, List<Span> b) {
    List<Span> all = new ArrayList<>(a.size() + b.size());
    all.addAll(a);
    all.addAll(b);
    return merge(all);
  }

  /** Intersection A & B. */
  public static List<Span> intersect(List<Span> a, List<Span> b) {
    List<Span> out = new ArrayList<>();
    for (Span sa : a) {
      for (Span sb : b) {
        long s = Math.max(sa.start(), sb.start());
        long e = Math.min(sa.end(), sb.end());
        if (s < e) {
          out.add(new Span(s, e));
        }
      }
    }
    return merge(out);
  }

  public static boolean inRange(long val, Span r) {
    return r.start() <= val && val < r.end();
  }

  public static boolean overlaps(Span r1, Span r2) {
    return r1.start() < r2.end() && r1.end() > r2.start();
  }

  public static boolean contained(Span r1, Span r2) {
    return r1.start() >= r2.start() && r1.end() <= r2.end();
  }
}
