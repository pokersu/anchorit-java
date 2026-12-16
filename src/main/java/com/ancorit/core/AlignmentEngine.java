package com.ancorit.core;

import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.SeqSmith;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Iterative Smith-Waterman alignment of source units onto a Markdown string —
 * the Java port of Rust {@code engine.rs} (anchorite's {@code align_anchors}).
 */
public final class AlignmentEngine {

  private static final int GAP_OPEN = -2;
  private static final int GAP_EXTEND = -2;
  private static final double MATCH_FRACTION = 0.9;
  private static final double NEW_COVERAGE_FRACTION = 0.9;

  // Rust `Regex::new(r"<!-{2,3}.*?>")`: `.` excludes only '\n' (not '\r' / Unicode line break).
  private static final Pattern PAGE_MARKER = Pattern.compile("<!-{2,3}[^\\n]*?>");

  private AlignmentEngine() {}

  // ---------------------------------------------------------------------
  // Internal fragments
  // ---------------------------------------------------------------------

  private static final class AnchorFragment {
    final TextUnit unit;
    final Seq seq;

    AnchorFragment(TextUnit unit, Seq seq) {
      this.unit = unit;
      this.seq = seq;
    }

    int len() {
      return seq.len();
    }

    @Override
    public boolean equals(Object o) {
      return o instanceof AnchorFragment f && f.unit.equals(unit);
    }

    @Override
    public int hashCode() {
      return unit.hashCode();
    }
  }

  private static final class DocumentFragment {
    final Seq seq;
    final long[] normalizedToSource;
    final int orderStart;
    final int orderEnd;

    DocumentFragment(Seq seq, long[] normalizedToSource, int orderStart, int orderEnd) {
      this.seq = seq;
      this.normalizedToSource = normalizedToSource;
      this.orderStart = orderStart;
      this.orderEnd = orderEnd;
    }

    int len() {
      return seq.len();
    }
  }

  private record Hsp(int fragIdx, Alignment alignment) {}

  private record AnchorHsp(AnchorFragment anchor, Alignment hsp) {}

  private record AssignedRange(AnchorFragment fragment, long start, long end) {}

  private record FragmentCandidates(int fragIdx, List<AnchorFragment> candidates) {}

  private record IterationResult(List<DocumentFragment> newSpans, List<AssignedRange> assigned) {}

  private record Pair(AnchorFragment candidate, Alignment alignment) {}

  // ---------------------------------------------------------------------
  // Fragment construction / slicing
  // ---------------------------------------------------------------------

  private static DocumentFragment makeDocumentFragment(
      String markdown, int orderStart, int orderEnd, int charStart, int charEnd, long[] byteAt) {
    String text =
        (charStart == 0 && charEnd == markdown.length())
            ? markdown
            : markdown.substring(charStart, charEnd);
    NormalizedText nt = TextNormalizer.trim(TextNormalizer.strict(text));
    long[] map = nt.sourceMap();
    long base = byteAt[charStart];
    if (base != 0) {
      for (int i = 0; i < map.length; i++) {
        map[i] += base;
      }
    }
    return new DocumentFragment(Seq.fromChars(nt.codepoints()), map, orderStart, orderEnd);
  }

  private static List<DocumentFragment> makeDocumentFragments(
      String markdown, int orderStart, int orderEnd) {
    List<DocumentFragment> out = new ArrayList<>();
    long[] byteAt = Utf8.byteOffsets(markdown);
    Matcher m = PAGE_MARKER.matcher(markdown);
    int start = 0;
    while (m.find()) {
      DocumentFragment f =
          makeDocumentFragment(markdown, orderStart, orderEnd, start, m.start(), byteAt);
      if (f.len() > 0) {
        out.add(f);
      }
      start = m.end();
    }
    if (start < markdown.length()) {
      DocumentFragment f =
          makeDocumentFragment(markdown, orderStart, orderEnd, start, markdown.length(), byteAt);
      if (f.len() > 0) {
        out.add(f);
      }
    }
    return out;
  }

  private static DocumentFragment sliceDocumentFragment(
      DocumentFragment span, int start, int end, int orderStart, int orderEnd) {
    if (start >= end) {
      return new DocumentFragment(Seq.fromChars(new int[0]), new long[] {0}, orderStart, orderEnd);
    }
    Seq sub = span.seq.slice(start, end);
    long[] map = Arrays.copyOfRange(span.normalizedToSource, start, end + 1);
    return new DocumentFragment(sub, map, orderStart, orderEnd);
  }

  // ---------------------------------------------------------------------
  // Candidate computation / high-confidence selection
  // ---------------------------------------------------------------------

  private static Map<Integer, List<Hsp>> computeCandidateAlignments(
      List<DocumentFragment> fragments,
      List<AnchorFragment> anchorSpans,
      boolean withUngapped) {
    Map<Integer, List<Hsp>> hsps = new HashMap<>();
    for (int i = 0; i < fragments.size(); i++) {
      DocumentFragment frag = fragments.get(i);
      List<Integer> compatible = new ArrayList<>();
      for (int idx = 0; idx < anchorSpans.size(); idx++) {
        int order = anchorSpans.get(idx).unit.sourceIndex();
        if (order < 0 || (order >= frag.orderStart && order < frag.orderEnd)) {
          compatible.add(idx);
        }
      }
      if (compatible.isEmpty()) {
        continue;
      }
      if (withUngapped) {
        for (int idx : compatible) {
          AnchorFragment a = anchorSpans.get(idx);
          List<Alignment> alns = Seq.topKUngapped(frag.seq, a.seq, 2);
          for (Alignment aln : alns) {
            hsps.computeIfAbsent(idx, k -> new ArrayList<>()).add(new Hsp(i, aln));
          }
        }
      } else {
        for (int idx : compatible) {
          AnchorFragment a = anchorSpans.get(idx);
          Alignment aln = Seq.localGlobalAlign(frag.seq, a.seq, GAP_OPEN, GAP_EXTEND);
          hsps.computeIfAbsent(idx, k -> new ArrayList<>()).add(new Hsp(i, aln));
        }
      }
    }
    return hsps;
  }

  private static List<FragmentCandidates> assignHighConfidenceSpans(
      List<DocumentFragment> fragments,
      List<AnchorFragment> anchorSpans,
      double uniquenessThreshold,
      double minOverlap,
      boolean withUngapped) {
    Map<Integer, List<Hsp>> hsps = computeCandidateAlignments(fragments, anchorSpans, withUngapped);
    Map<Integer, List<AnchorHsp>> assignments = new HashMap<>();

    for (int idx = 0; idx < anchorSpans.size(); idx++) {
      AnchorFragment a = anchorSpans.get(idx);
      List<Hsp> list = hsps.get(idx);
      if (list == null || list.isEmpty()) {
        continue;
      }
      List<Hsp> sorted = new ArrayList<>(list);
      sorted.sort((x, y) -> Integer.compare(y.alignment().score(), x.alignment().score()));
      Hsp best = sorted.get(0);
      if (sorted.size() > 1
          && sorted.get(1).alignment().score() >= best.alignment().score() * uniquenessThreshold) {
        continue;
      }
      if (best.alignment().stats().len() >= minOverlap * a.len()) {
        assignments.computeIfAbsent(best.fragIdx(), k -> new ArrayList<>())
            .add(new AnchorHsp(a, best.alignment()));
      }
    }

    List<FragmentCandidates> result = new ArrayList<>();
    for (Map.Entry<Integer, List<AnchorHsp>> e : new TreeMap<>(assignments).entrySet()) {
      List<AnchorHsp> list = e.getValue();
      list.sort((x, y) -> Integer.compare(y.hsp().score(), x.hsp().score()));
      List<AnchorFragment> candidates = new ArrayList<>(list.size());
      for (AnchorHsp ah : list) {
        candidates.add(ah.anchor());
      }
      result.add(new FragmentCandidates(e.getKey(), candidates));
    }
    return result;
  }

  // ---------------------------------------------------------------------
  // Span assignment
  // ---------------------------------------------------------------------

  private static boolean inRange(int val, int start, int end) {
    return start <= val && val < end;
  }

  private static boolean orderConsistent(
      Span r, int order, Map<Integer, List<Span>> orderSpans) {
    long lower = r.start();
    long upper = r.end();
    for (Map.Entry<Integer, List<Span>> e : orderSpans.entrySet()) {
      if (e.getKey() < order) {
        for (Span s : e.getValue()) {
          lower = Math.max(lower, s.end());
        }
      } else if (e.getKey() > order) {
        for (Span s : e.getValue()) {
          upper = Math.min(upper, s.start());
        }
      }
    }
    return r.start() >= lower && r.end() <= upper;
  }

  private static int[] orderRangeForRange(
      int orderStart, int orderEnd, Span spanRange, Map<Integer, Span> orderSpans) {
    int start = orderStart;
    int end = orderEnd;
    for (Map.Entry<Integer, Span> e : orderSpans.entrySet()) {
      if (e.getValue().start() <= spanRange.start()) {
        start = Math.max(start, e.getKey());
      }
      if (e.getValue().end() >= spanRange.end()) {
        end = Math.min(end, e.getKey() + 1);
      }
    }
    return new int[] {start, end};
  }

  private record AssignResult(List<AssignedRange> assignments, List<DocumentFragment> newSpans) {}

  private static AssignResult assignSpans(DocumentFragment fragment, List<AnchorFragment> candidates) {
    List<AnchorFragment> filtered = new ArrayList<>();
    for (AnchorFragment c : candidates) {
      int order = c.unit.sourceIndex();
      if (order < 0 || inRange(order, fragment.orderStart, fragment.orderEnd)) {
        filtered.add(c);
      }
    }

    List<Pair> pairs = new ArrayList<>(filtered.size());
    for (AnchorFragment c : filtered) {
      Alignment aln = Seq.localGlobalAlign(fragment.seq, c.seq, GAP_OPEN, GAP_EXTEND);
      pairs.add(new Pair(c, aln));
    }
    pairs.sort((x, y) -> Integer.compare(y.alignment().score(), x.alignment().score()));

    List<AssignedRange> assignments = new ArrayList<>();
    List<Span> covered = new ArrayList<>();
    Map<Integer, List<Span>> orderSpans = new HashMap<>();

    for (Pair pair : pairs) {
      AnchorFragment candidate = pair.candidate();
      Alignment alignment = pair.alignment();
      if (alignment.stats().numExactMatches() < candidate.len() * MATCH_FRACTION) {
        continue;
      }
      Span r = new Span(alignment.aStart(), alignment.aEnd());
      int order = candidate.unit.sourceIndex();
      if (order >= 0 && !orderConsistent(r, order, orderSpans)) {
        continue;
      }
      List<Span> rUncovered = RangeOps.subtract(List.of(r), covered);
      long uncoveredChars = 0;
      for (Span s : rUncovered) {
        uncoveredChars += s.len();
      }
      if (uncoveredChars < candidate.len() * NEW_COVERAGE_FRACTION) {
        continue;
      }
      if (order >= 0) {
        orderSpans.computeIfAbsent(order, k -> new ArrayList<>()).addAll(rUncovered);
      }
      covered = RangeOps.union(covered, rUncovered);

      long docStart = fragment.normalizedToSource[(int) rUncovered.get(0).start()];
      long docEnd =
          fragment.normalizedToSource
              [(int) rUncovered.get(rUncovered.size() - 1).end()];
      assignments.add(new AssignedRange(candidate, docStart, docEnd));
    }

    Map<Integer, Span> orderSpanBounds = new HashMap<>();
    for (Map.Entry<Integer, List<Span>> e : orderSpans.entrySet()) {
      long minStart = Long.MAX_VALUE;
      long maxEnd = Long.MIN_VALUE;
      for (Span s : e.getValue()) {
        minStart = Math.min(minStart, s.start());
        maxEnd = Math.max(maxEnd, s.end());
      }
      orderSpanBounds.put(e.getKey(), new Span(minStart, maxEnd));
    }

    List<Span> uncovered = RangeOps.subtract(List.of(new Span(0, fragment.len())), covered);
    List<DocumentFragment> newSpans = new ArrayList<>();
    for (Span s : uncovered) {
      int[] pr = orderRangeForRange(fragment.orderStart, fragment.orderEnd, s, orderSpanBounds);
      DocumentFragment nf =
          sliceDocumentFragment(fragment, (int) s.start(), (int) s.end(), pr[0], pr[1]);
      if (nf.len() > 0) {
        newSpans.add(nf);
      }
    }
    return new AssignResult(assignments, newSpans);
  }

  // ---------------------------------------------------------------------
  // Iteration
  // ---------------------------------------------------------------------

  private static IterationResult processIteration(
      int iterationNum,
      List<DocumentFragment> spans,
      Set<AnchorFragment> anchorSpans,
      double uniquenessThreshold,
      double minOverlap) {
    List<AnchorFragment> sortedAnchors = new ArrayList<>(anchorSpans);
    sortedAnchors.sort(
        (a, b) -> {
          int c =
              Integer.compare(
                  Math.max(0, a.unit.sourceIndex()), Math.max(0, b.unit.sourceIndex()));
          if (c != 0) {
            return c;
          }
          return TextNormalizer.rustStringCompare(a.unit.text(), b.unit.text());
        });

    List<FragmentCandidates> candidates =
        assignHighConfidenceSpans(
            spans, sortedAnchors, uniquenessThreshold, minOverlap, iterationNum == 1);

    if (candidates.isEmpty()) {
      return new IterationResult(new ArrayList<>(spans), List.of());
    }

    List<DocumentFragment> newSpans = new ArrayList<>();
    List<AssignedRange> allAssigned = new ArrayList<>();
    boolean[] matchedSpans = new boolean[spans.size()];

    for (FragmentCandidates fc : candidates) {
      matchedSpans[fc.fragIdx()] = true;
      AssignResult res = assignSpans(spans.get(fc.fragIdx()), fc.candidates());
      if (!res.assignments().isEmpty()) {
        allAssigned.addAll(res.assignments());
      }
      newSpans.addAll(res.newSpans());
    }

    for (int i = 0; i < spans.size(); i++) {
      if (!matchedSpans[i]) {
        newSpans.add(spans.get(i));
      }
    }
    return new IterationResult(newSpans, allAssigned);
  }

  // ---------------------------------------------------------------------
  // Public entry points
  // ---------------------------------------------------------------------

  /** Align anchors to a Markdown string and return each anchor's UTF-8 byte span. */
  public static Map<Anchor, Span> alignAnchors(
      String markdown, List<Anchor> anchors, double uniquenessThreshold, double minOverlap) {
    Map<TextUnit, Anchor> unitToAnchor = new HashMap<>();
    List<TextUnit> units = new ArrayList<>();
    for (Anchor a : anchors) {
      TextUnit u = new TextUnit(a.text(), a.boxes().get(0), a.page());
      units.add(u);
      unitToAnchor.putIfAbsent(u, a);
    }
    List<AlignedSpan> spans = alignCore(markdown, units, uniquenessThreshold, minOverlap);
    Map<Anchor, Span> result = new HashMap<>();
    for (AlignedSpan s : spans) {
      Anchor anchor = unitToAnchor.get(s.unit());
      if (anchor != null) {
        result.put(anchor, new Span(s.start(), s.end()));
      }
    }
    return result;
  }

  /** Generalized entry point: source units -> aligned UTF-8 byte spans. */
  public static List<AlignedSpan> align(
      String markdown, List<TextUnit> units, double uniquenessThreshold, double minOverlap) {
    return alignCore(markdown, units, uniquenessThreshold, minOverlap);
  }

  private static List<AlignedSpan> alignCore(
      String markdown, List<TextUnit> units, double uniquenessThreshold, double minOverlap) {
    Set<AnchorFragment> anchorSpans = new LinkedHashSet<>();
    for (TextUnit u : units) {
      NormalizedText q = TextNormalizer.trim(TextNormalizer.strict(u.text()));
      if (!q.isEmpty()) {
        anchorSpans.add(new AnchorFragment(u, Seq.fromChars(q.codepoints())));
      }
    }
    if (anchorSpans.isEmpty()) {
      return List.of();
    }

    int maxOrder = units.isEmpty() ? 0 : Integer.MIN_VALUE;
    for (TextUnit u : units) {
      maxOrder = Math.max(maxOrder, u.sourceIndex());
    }
    List<DocumentFragment> spans = makeDocumentFragments(markdown, 0, maxOrder + 1);

    List<AssignedRange> allAssigned = new ArrayList<>();
    int iteration = 0;
    while (true) {
      iteration++;
      IterationResult r =
          processIteration(iteration, spans, anchorSpans, uniquenessThreshold, minOverlap);
      boolean assignedThisIter = !r.assigned().isEmpty();
      spans = r.newSpans();
      if (assignedThisIter) {
        Set<AnchorFragment> assignedSet = new HashSet<>();
        for (AssignedRange ar : r.assigned()) {
          assignedSet.add(ar.fragment());
        }
        anchorSpans.removeAll(assignedSet);
        allAssigned.addAll(r.assigned());
      }
      if (anchorSpans.isEmpty() || (iteration > 1 && !assignedThisIter)) {
        break;
      }
    }

    List<AlignedSpan> result = new ArrayList<>();
    for (AssignedRange ar : allAssigned) {
      result.add(new AlignedSpan(ar.fragment().unit, ar.start(), ar.end(), 0, 0.0));
    }
    result.sort(
        Comparator.comparingInt((AlignedSpan s) -> s.unit().sourceIndex())
            .thenComparingLong(AlignedSpan::start));
    return result;
  }
}
