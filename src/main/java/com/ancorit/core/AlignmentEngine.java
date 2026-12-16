package com.ancorit.core;

import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.SeqSmith;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Iterative Smith-Waterman alignment of source units onto a Markdown string —
 * the Java port of anchorite's {@code bbox_alignment.py} {@code align_anchors}.
 *
 * <p>Faithful to the original: document fragmentation on {@code <!--...-->}
 * markers, an ungapped top-k first pass, uniqueness/overlap gating, span
 * assignment with source-order consistency and new-coverage, then fragment
 * splitting and iteration to convergence.
 */
public final class AlignmentEngine {

  private static final int GAP_OPEN = -2;
  private static final int GAP_EXTEND = -2;
  private static final double MATCH_FRACTION = 0.9;
  private static final double NEW_COVERAGE_FRACTION = 0.9;

  private static final Pattern PAGE_MARKER = Pattern.compile("<!-{2,3}.*?-->");

  private AlignmentEngine() {}

  // ---------------------------------------------------------------------
  // Internal fragments
  // ---------------------------------------------------------------------

  private static final class AnchorFragment {
    final TextUnit unit;
    final int[] normalized;
    final int[] normalizedToSource;

    AnchorFragment(TextUnit unit, int[] normalized, int[] normalizedToSource) {
      this.unit = unit;
      this.normalized = normalized;
      this.normalizedToSource = normalizedToSource;
    }

    int len() {
      return normalized.length;
    }

    // Value equality on the unit — mirrors anchorite's frozenset-like
    // `set[_AnchorFragment]` deduplication (dataclass eq on the anchor).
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
    final int[] normalized;
    final int[] normalizedToSource;
    final int orderStart;
    final int orderEnd;

    DocumentFragment(int[] normalized, int[] normalizedToSource, int orderStart, int orderEnd) {
      this.normalized = normalized;
      this.normalizedToSource = normalizedToSource;
      this.orderStart = orderStart;
      this.orderEnd = orderEnd;
    }

    int len() {
      return normalized.length;
    }
  }

  private record Hsp(int fragIdx, Alignment alignment) {}

  private record AnchorHsp(AnchorFragment anchor, Alignment hsp) {}

  private record AssignedRange(AnchorFragment fragment, int start, int end) {}

  private record FragmentCandidates(DocumentFragment fragment, List<AnchorFragment> candidates) {}

  private record IterationResult(List<DocumentFragment> newSpans, List<AssignedRange> assigned) {}

  // ---------------------------------------------------------------------
  // Fragment construction / slicing
  // ---------------------------------------------------------------------

  // Dual-path alignment: ASCII uses the dense byte matrix (1:1 with the
  // original), non-ASCII switches to Unicode code points with rule scoring.
  private static boolean isAsciiOnly(int[] cps) {
    for (int cp : cps) {
      if (cp > 0x7F) {
        return false;
      }
    }
    return true;
  }

  private static byte[] encodeAscii(int[] cps) {
    byte[] out = new byte[cps.length];
    for (int i = 0; i < cps.length; i++) {
      int idx = TextNormalizer.ALIGN_ALPHABET_STRICT.indexOf((char) cps[i]);
      if (idx < 0) {
        throw new IllegalArgumentException("code point not in ASCII alphabet");
      }
      out[i] = (byte) idx;
    }
    return out;
  }

  /**
   * Per-pair dual-path dispatch, mirroring Rust {@code Seq} + {@code sequence::*}
   * (byte matrix only when both sequences are pure ASCII, Unicode rule scoring otherwise).
   */
  private static List<Alignment> alignLocalGlobalMany(int[] frag, List<int[]> queries) {
    boolean fragAscii = isAsciiOnly(frag);
    byte[] fb = fragAscii ? encodeAscii(frag) : null;
    List<Alignment> out = new ArrayList<>(queries.size());
    for (int[] q : queries) {
      if (fragAscii && isAsciiOnly(q)) {
        out.add(
            SeqSmith.localGlobalAlign(
                fb, encodeAscii(q), TextNormalizer.SCORE_MATRIX_STRICT, GAP_OPEN, GAP_EXTEND));
      } else {
        out.add(SeqSmith.localGlobalAlignUnicode(frag, q, GAP_OPEN, GAP_EXTEND));
      }
    }
    return out;
  }

  private static List<List<Alignment>> alignTopKMany(int[] frag, List<int[]> queries) {
    boolean fragAscii = isAsciiOnly(frag);
    byte[] fb = fragAscii ? encodeAscii(frag) : null;
    List<List<Alignment>> out = new ArrayList<>(queries.size());
    for (int[] q : queries) {
      if (fragAscii && isAsciiOnly(q)) {
        out.add(
            SeqSmith.topKUngappedLocalAlign(
                fb, encodeAscii(q), TextNormalizer.SCORE_MATRIX_STRICT, 2, false, false));
      } else {
        out.add(SeqSmith.topKUngappedLocalAlignUnicode(frag, q, 2, false, false));
      }
    }
    return out;
  }

  private static DocumentFragment makeDocumentFragment(
      String markdown, int orderStart, int orderEnd, int s, int e) {
    String text = (s == 0 && e == markdown.length()) ? markdown : markdown.substring(s, e);
    NormalizedText nt = TextNormalizer.trim(TextNormalizer.strict(text));
    int[] map = nt.sourceMap();
    if (s != 0) {
      for (int i = 0; i < map.length; i++) {
        map[i] += s;
      }
    }
    return new DocumentFragment(nt.codepoints(), map, orderStart, orderEnd);
  }

  private static List<DocumentFragment> makeDocumentFragments(
      String markdown, int orderStart, int orderEnd) {
    List<DocumentFragment> out = new ArrayList<>();
    int start = 0;
    Matcher m = PAGE_MARKER.matcher(markdown);
    while (m.find()) {
      DocumentFragment f = makeDocumentFragment(markdown, orderStart, orderEnd, start, m.start());
      if (f.len() > 0) {
        out.add(f);
      }
      start = m.end();
    }
    if (start < markdown.length()) {
      DocumentFragment f = makeDocumentFragment(markdown, orderStart, orderEnd, start, markdown.length());
      if (f.len() > 0) {
        out.add(f);
      }
    }
    return out;
  }

  private static DocumentFragment sliceDocumentFragment(
      DocumentFragment span, int start, int end, int orderStart, int orderEnd) {
    if (start >= end) {
      return new DocumentFragment(new int[0], new int[] {0}, orderStart, orderEnd);
    }
    int[] nSub = java.util.Arrays.copyOfRange(span.normalized, start, end);
    int[] mapSub = java.util.Arrays.copyOfRange(span.normalizedToSource, start, end + 1);
    return new DocumentFragment(nSub, mapSub, orderStart, orderEnd);
  }

  // ---------------------------------------------------------------------
  // Candidate computation / high-confidence selection
  // ---------------------------------------------------------------------

  private static Map<AnchorFragment, List<Hsp>> computeCandidateAlignments(
      List<DocumentFragment> fragments, List<AnchorFragment> anchorSpans, boolean withUngapped) {
    Map<AnchorFragment, List<Hsp>> hsps = new HashMap<>();
    for (int i = 0; i < fragments.size(); i++) {
      DocumentFragment frag = fragments.get(i);
      List<AnchorFragment> compatible = new ArrayList<>();
      for (AnchorFragment a : anchorSpans) {
        int order = a.unit.sourceIndex();
        if (order < 0 || (order >= frag.orderStart && order < frag.orderEnd)) {
          compatible.add(a);
        }
      }
      if (compatible.isEmpty()) {
        continue;
      }
      List<int[]> queries = new ArrayList<>();
      for (AnchorFragment a : compatible) {
        queries.add(a.normalized);
      }
      if (withUngapped) {
        List<List<Alignment>> results = alignTopKMany(frag.normalized, queries);
        for (int j = 0; j < compatible.size(); j++) {
          AnchorFragment a = compatible.get(j);
          for (Alignment aln : results.get(j)) {
            hsps.computeIfAbsent(a, k -> new ArrayList<>()).add(new Hsp(i, aln));
          }
        }
      } else {
        List<Alignment> results = alignLocalGlobalMany(frag.normalized, queries);
        for (int j = 0; j < compatible.size(); j++) {
          hsps.computeIfAbsent(compatible.get(j), k -> new ArrayList<>()).add(new Hsp(i, results.get(j)));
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
    Map<AnchorFragment, List<Hsp>> hsps = computeCandidateAlignments(fragments, anchorSpans, withUngapped);
    Map<Integer, List<AnchorHsp>> assignments = new HashMap<>();

    for (AnchorFragment a : anchorSpans) {
      List<Hsp> list = hsps.get(a);
      if (list == null || list.isEmpty()) {
        continue;
      }
      list.sort(Comparator.comparingInt((Hsp h) -> h.alignment().score()).reversed());
      Hsp best = list.get(0);
      if (list.size() > 1 && list.get(1).alignment().score() >= best.alignment().score() * uniquenessThreshold) {
        continue;
      }
      if (best.alignment().stats().len() >= minOverlap * a.len()) {
        assignments.computeIfAbsent(best.fragIdx(), k -> new ArrayList<>()).add(new AnchorHsp(a, best.alignment()));
      }
    }

    List<FragmentCandidates> result = new ArrayList<>();
    assignments.entrySet().stream()
        .sorted(Map.Entry.comparingByKey())
        .forEach(
            e -> {
              e.getValue().sort((x, y) -> Integer.compare(y.hsp().score(), x.hsp().score()));
              result.add(
                  new FragmentCandidates(
                      fragments.get(e.getKey()),
                      e.getValue().stream().map(AnchorHsp::anchor).toList()));
            });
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
    int lower = r.start();
    int upper = r.end();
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
    List<int[]> queries = new ArrayList<>();
    for (AnchorFragment c : filtered) {
      queries.add(c.normalized);
    }
    List<Alignment> alignments = alignLocalGlobalMany(fragment.normalized, queries);

    List<Object[]> pairs = new ArrayList<>(); // {fragment, alignment}
    for (int i = 0; i < filtered.size(); i++) {
      pairs.add(new Object[] {filtered.get(i), alignments.get(i)});
    }
    pairs.sort((x, y) -> Integer.compare(((Alignment) y[1]).score(), ((Alignment) x[1]).score()));

    List<AssignedRange> assignments = new ArrayList<>();
    List<Span> covered = new ArrayList<>();
    Map<Integer, List<Span>> orderSpans = new HashMap<>();

    for (Object[] pair : pairs) {
      AnchorFragment candidate = (AnchorFragment) pair[0];
      Alignment alignment = (Alignment) pair[1];
      if (alignment.stats().numExactMatches() < candidate.len() * MATCH_FRACTION) {
        continue;
      }
      Span r = new Span(alignment.aStart(), alignment.aEnd());
      int order = candidate.unit.sourceIndex();
      if (order >= 0 && !orderConsistent(r, order, orderSpans)) {
        continue;
      }
      List<Span> rUncovered = RangeOps.subtract(List.of(r), covered);
      int uncoveredChars = 0;
      for (Span s : rUncovered) {
        uncoveredChars += s.length();
      }
      if (uncoveredChars < candidate.len() * NEW_COVERAGE_FRACTION) {
        continue;
      }
      if (order >= 0) {
        orderSpans.computeIfAbsent(order, k -> new ArrayList<>()).addAll(rUncovered);
      }
      covered = RangeOps.union(covered, rUncovered);

      int docStart = fragment.normalizedToSource[rUncovered.get(0).start()];
      int docEnd = fragment.normalizedToSource[rUncovered.get(rUncovered.size() - 1).end()];
      assignments.add(new AssignedRange(candidate, docStart, docEnd));
    }

    Map<Integer, Span> orderSpanBounds = new HashMap<>();
    orderSpans.entrySet().stream()
        .sorted(Map.Entry.comparingByKey())
        .forEach(
            e -> {
              List<Span> spans = e.getValue();
              int minStart = spans.stream().mapToInt(Span::start).min().orElse(0);
              int maxEnd = spans.stream().mapToInt(Span::end).max().orElse(0);
              orderSpanBounds.put(e.getKey(), new Span(minStart, maxEnd));
            });

    List<Span> uncovered = RangeOps.subtract(List.of(new Span(0, fragment.len())), covered);
    List<DocumentFragment> newSpans = new ArrayList<>();
    for (Span s : uncovered) {
      int[] pr = orderRangeForRange(fragment.orderStart, fragment.orderEnd, s, orderSpanBounds);
      DocumentFragment nf = sliceDocumentFragment(fragment, s.start(), s.end(), pr[0], pr[1]);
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
        Comparator.comparingInt((AnchorFragment a) -> Math.max(0, a.unit.sourceIndex()))
            .thenComparing(a -> a.unit.text()));

    List<FragmentCandidates> candidates =
        assignHighConfidenceSpans(
            spans, sortedAnchors, uniquenessThreshold, minOverlap, iterationNum == 1);

    if (candidates.isEmpty()) {
      return new IterationResult(spans, List.of());
    }

    List<DocumentFragment> newSpans = new ArrayList<>();
    List<AssignedRange> allAssigned = new ArrayList<>();
    Set<DocumentFragment> matchedSpans = new LinkedHashSet<>();

    for (FragmentCandidates fc : candidates) {
      matchedSpans.add(fc.fragment());
      AssignResult res = assignSpans(fc.fragment(), fc.candidates());
      if (!res.assignments().isEmpty()) {
        allAssigned.addAll(res.assignments());
      }
      newSpans.addAll(res.newSpans());
    }

    for (DocumentFragment s : spans) {
      if (!matchedSpans.contains(s)) {
        newSpans.add(s);
      }
    }
    return new IterationResult(newSpans, allAssigned);
  }

  // ---------------------------------------------------------------------
  // Public entry points
  // ---------------------------------------------------------------------

  /**
   * Align a sequence of {@link Anchor}s to a Markdown string and return each
   * anchor's {@code (start, end)} character range (anchorite's {@code align}).
   */
  public static Map<Anchor, Span> alignAnchors(
      String markdown, List<Anchor> anchors, double uniquenessThreshold, double minOverlap) {
    Map<TextUnit, Anchor> unitToAnchor = new HashMap<>();
    List<TextUnit> units = new ArrayList<>();
    for (Anchor a : anchors) {
      TextUnit u = a.toTextUnit();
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

  /** Generalized entry point (source units -> aligned spans). */
  public static List<AlignedSpan> align(
      String derivedText, List<TextUnit> units, AlignOptions options) {
    return alignCore(derivedText, units, options.uniquenessThreshold(), options.minOverlap());
  }

  private static List<AlignedSpan> alignCore(
      String markdown, List<TextUnit> units, double uniquenessThreshold, double minOverlap) {
    Set<AnchorFragment> anchorSpans = new LinkedHashSet<>();
    for (TextUnit u : units) {
      NormalizedText q = TextNormalizer.trim(TextNormalizer.strict(u.text()));
      if (q.length() > 0) {
        anchorSpans.add(new AnchorFragment(u, q.codepoints(), q.sourceMap()));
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
      IterationResult r = processIteration(iteration, spans, anchorSpans, uniquenessThreshold, minOverlap);
      spans = r.newSpans();
      if (!r.assigned().isEmpty()) {
        allAssigned.addAll(r.assigned());
        Set<AnchorFragment> assignedSet = new HashSet<>();
        for (AssignedRange ar : r.assigned()) {
          assignedSet.add(ar.fragment());
        }
        anchorSpans.removeAll(assignedSet);
      }
      if (anchorSpans.isEmpty() || (iteration > 1 && r.assigned().isEmpty())) {
        break;
      }
    }

    List<AlignedSpan> result = new ArrayList<>();
    for (AssignedRange ar : allAssigned) {
      result.add(
          new AlignedSpan(
              ar.fragment().unit, ar.start(), ar.end(), 0, 0.0));
    }
    result.sort(
        Comparator.comparingInt((AlignedSpan s) -> s.unit().sourceIndex())
            .thenComparingInt(AlignedSpan::start));
    return result;
  }
}
