package com.ancorit.core.alignment;

import java.util.ArrayList;
import java.util.List;

/**
 * The result of aligning sequence A (reference) against sequence B (query),
 * matching seq-smith's {@code Alignment}: {@code score}, {@code stats}, {@code fragments}.
 */
public record Alignment(int score, AlignmentStats stats, List<Fragment> fragments) {

  public Alignment(int score, AlignmentStats stats, List<Fragment> fragments) {
    this.score = score;
    this.stats = stats;
    this.fragments = List.copyOf(fragments);
  }

  /** Half-open {@code [start, end)} span of sequence A consumed by this alignment. */
  public int aStart() {
    return fragments.isEmpty() ? 0 : fragments.get(0).aStart();
  }

  public int aEnd() {
    if (fragments.isEmpty()) {
      return 0;
    }
    Fragment last = fragments.get(fragments.size() - 1);
    // AGap consumes B only, so A does not advance.
    return last.type() == FragmentType.AGap ? last.aStart() : last.aStart() + last.len();
  }

  /** Half-open {@code [start, end)} span of sequence B consumed by this alignment. */
  public int bStart() {
    return fragments.isEmpty() ? 0 : fragments.get(0).bStart();
  }

  public int bEnd() {
    if (fragments.isEmpty()) {
      return 0;
    }
    Fragment last = fragments.get(fragments.size() - 1);
    // BGap consumes A only, so B does not advance.
    return last.type() == FragmentType.BGap ? last.bStart() : last.bStart() + last.len();
  }

  /** Merge adjacent same-type fragments into longer runs. */
  public static List<Fragment> merge(List<Fragment> raw) {
    List<Fragment> merged = new ArrayList<>();
    for (Fragment f : raw) {
      if (merged.isEmpty()) {
        merged.add(f);
        continue;
      }
      int last = merged.size() - 1;
      Fragment prev = merged.get(last);
      if (prev.type() == f.type()) {
        merged.set(last, new Fragment(prev.type(), prev.aStart(), prev.bStart(), prev.len() + 1));
      } else {
        merged.add(f);
      }
    }
    return merged;
  }
}
