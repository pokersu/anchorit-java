package com.ancorit.core;

import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.Fragment;
import com.ancorit.core.alignment.FragmentType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Quote resolution back to source locations — the 1:1 port of Rust {@code resolve.rs}. */
public final class Resolver {

  private static final int GAP_OPEN = -2;
  private static final int GAP_EXTEND = -2;
  private static final int MIN_SCORE = 15;
  private static final double WARN_COVERAGE = 0.5;
  private static final double FAIL_COVERAGE = 0.3;

  private Resolver() {}

  private static Alignment localAlignRSeq(Seq text, Seq query) {
    return Seq.localAlign(text, query, true, GAP_OPEN, GAP_EXTEND);
  }

  /**
   * Rust {@code found.sort_by_cached_key(|l| encode_location(l)); found.dedup();}:
   * sort by compact location encoding in Unicode code point order (stable), then dedup.
   */
  private static List<Location> sortAndDedup(List<Location> found) {
    List<Location> sorted = new ArrayList<>(found);
    sorted.sort(
        Comparator.comparing(Locations::encode, TextNormalizer::rustStringCompare));
    List<Location> out = new ArrayList<>();
    for (Location l : sorted) {
      if (out.isEmpty() || !out.get(out.size() - 1).equals(l)) {
        out.add(l);
      }
    }
    return out;
  }

  private static void collectOverlapping(
      long textStart, long textEnd, List<ValidationSpan> validationMap, List<Location> found) {
    for (ValidationSpan v : validationMap) {
      if (v.start() >= textEnd) {
        break;
      }
      if (v.end() > textStart) {
        found.add(v.location());
      }
    }
  }

  private static int processAlignment(
      Alignment aln,
      NormalizedText normText,
      List<ValidationSpan> validationMap,
      Seq current,
      List<Location> found) {
    int matched = 0;
    for (Fragment f : aln.fragments()) {
      if (f.type() == FragmentType.BGap) {
        continue;
      }
      current.maskRange(f.bStart(), f.len());
      if (f.type() == FragmentType.Match) {
        collectOverlapping(
            normText.sourceStart(f.aStart()),
            normText.sourceStart(f.aStart() + f.len()),
            validationMap,
            found);
        matched += f.len();
      } else {
        matched += f.len();
      }
    }
    return matched;
  }

  private static List<Location> fuzzyResolveQuote(
      NormalizedText normText, List<ValidationSpan> validationMap, String quote) {
    String clean = TextNormalizer.rustTrim(quote);
    if (clean.isEmpty()) {
      return List.of();
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.isEmpty()) {
      return List.of();
    }

    Seq textSeq = Seq.fromChars(normText.codepoints());
    Seq current = Seq.fromChars(normQuote.codepoints());
    int totalLen = current.len();

    List<Location> found = new ArrayList<>();
    int matchedLen = 0;

    for (int iter = 0; iter < 10; iter++) {
      if (current.allMasked()) {
        break;
      }
      Alignment aln = localAlignRSeq(textSeq, current);
      if (aln.score() < MIN_SCORE) {
        break;
      }
      int matched = processAlignment(aln, normText, validationMap, current, found);
      if (matched == 0) {
        break;
      }
      matchedLen += matched;
    }

    if (matchedLen < totalLen * WARN_COVERAGE && matchedLen < totalLen * FAIL_COVERAGE) {
      return List.of();
    }
    return sortAndDedup(found);
  }

  /** Resolve quotes against annotated Markdown (anchorite's {@code resolve}). */
  public static Map<String, List<Location>> resolve(String annotatedMd, List<String> quotes) {
    StrippedMarkdown stripped = Stripper.strip(annotatedMd);
    NormalizedText normText = TextNormalizer.strict(stripped.plainText(), true);
    Map<String, List<Location>> result = new HashMap<>();
    for (String quote : quotes) {
      result.put(quote, fuzzyResolveQuote(normText, stripped.validationMap(), quote));
    }
    return result;
  }

  /** Boolean grounding check (anchorite's {@code is_quote_grounded}). */
  public static boolean isQuoteGrounded(String text, String quote) {
    return isQuoteGroundedWith(text, quote, MIN_SCORE, FAIL_COVERAGE);
  }

  public static boolean isQuoteGroundedWith(
      String text, String quote, int minScore, double failCoverage) {
    String clean = TextNormalizer.rustTrim(quote);
    if (clean.isEmpty()) {
      return false;
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.isEmpty()) {
      return false;
    }
    NormalizedText normText = TextNormalizer.strict(text, true);
    if (normText.isEmpty()) {
      return false;
    }

    Seq textSeq = Seq.fromChars(normText.codepoints());
    Seq current = Seq.fromChars(normQuote.codepoints());
    int totalLen = current.len();
    int matchedLen = 0;

    for (int iter = 0; iter < 10; iter++) {
      if (current.allMasked()) {
        break;
      }
      Alignment aln = localAlignRSeq(textSeq, current);
      int qStart = aln.bStart();
      int qEnd = aln.bEnd();
      if (aln.score() < minScore || qStart >= qEnd) {
        break;
      }
      current.maskRange(qStart, qEnd - qStart);
      matchedLen += qEnd - qStart;
    }
    return matchedLen >= totalLen * failCoverage;
  }

  /** Locate a quote's {@code [start, end)} UTF-8 byte span. */
  public static Span locateQuoteSpan(String text, String quote) {
    return locateQuoteSpanWith(text, quote, MIN_SCORE, WARN_COVERAGE, FAIL_COVERAGE);
  }

  public static Span locateQuoteSpanWith(
      String text, String quote, int minScore, double warnCoverage, double failCoverage) {
    String clean = TextNormalizer.rustTrim(quote);
    if (clean.isEmpty()) {
      return null;
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.isEmpty()) {
      return null;
    }
    NormalizedText normText = TextNormalizer.strict(text, true);
    if (normText.isEmpty()) {
      return null;
    }

    Alignment aln = localAlignRSeq(Seq.fromChars(normText.codepoints()), Seq.fromChars(normQuote.codepoints()));
    int refStart = aln.aStart();
    int refEnd = aln.aEnd();
    if (aln.score() < minScore || refStart >= refEnd) {
      return null;
    }
    int qStart = aln.bStart();
    int qEnd = aln.bEnd();
    int matchedLen = qEnd - qStart;
    int totalLen = normQuote.len();
    if (matchedLen < totalLen * warnCoverage && matchedLen < totalLen * failCoverage) {
      return null;
    }
    return new Span(normText.sourceStart(refStart), normText.sourceStart(refEnd));
  }

  /** Resolve a quote against stored SpanAnchors (anchorite's {@code resolve_quote}). */
  public static List<Location> resolveQuote(
      String markdown, List<SpanAnchor> spans, String quote) {
    return resolveQuoteWith(markdown, spans, quote, MIN_SCORE, WARN_COVERAGE, FAIL_COVERAGE);
  }

  public static List<Location> resolveQuoteWith(
      String markdown,
      List<SpanAnchor> spans,
      String quote,
      int minScore,
      double warnCoverage,
      double failCoverage) {
    String clean = TextNormalizer.rustTrim(quote);
    if (clean.isEmpty()) {
      return List.of();
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.isEmpty()) {
      return List.of();
    }
    NormalizedText normText = TextNormalizer.strict(markdown, true);

    List<SpanAnchor> sortedSpans = new ArrayList<>(spans);
    sortedSpans.sort(Comparator.comparingLong(s -> s.span().start()));
    long[] spanStarts = new long[sortedSpans.size()];
    long[] maxEndPrefix = new long[sortedSpans.size()];
    long running = 0;
    for (int i = 0; i < sortedSpans.size(); i++) {
      SpanAnchor sa = sortedSpans.get(i);
      spanStarts[i] = sa.span().start();
      running = Math.max(running, sa.span().end());
      maxEndPrefix[i] = running;
    }

    Seq textSeq = Seq.fromChars(normText.codepoints());
    Seq current = Seq.fromChars(normQuote.codepoints());
    int totalLen = current.len();

    List<Location> found = new ArrayList<>();
    int matchedLen = 0;

    for (int iter = 0; iter < 10; iter++) {
      if (current.allMasked()) {
        break;
      }
      Alignment aln = localAlignRSeq(textSeq, current);
      if (aln.score() < minScore) {
        break;
      }
      boolean matchedAny = false;
      for (Fragment f : aln.fragments()) {
        if (f.type() == FragmentType.BGap) {
          continue;
        }
        current.maskRange(f.bStart(), f.len());
        matchedLen += f.len();
        matchedAny = true;
        if (f.type() == FragmentType.Match) {
          int ms = f.aStart();
          int me = f.aStart() + f.len();
          while (ms < me && textSeq.isSpace(ms)) {
            ms++;
          }
          while (me > ms && textSeq.isSpace(me - 1)) {
            me--;
          }
          if (ms >= me) {
            continue;
          }
          long textStart = normText.sourceStart(ms);
          long textEnd = normText.sourceStart(me);
          int hi = partitionPoint(spanStarts, textEnd, false);
          int lo = partitionPoint(maxEndPrefix, textStart, true);
          for (int i = lo; i < hi; i++) {
            SpanAnchor sa = sortedSpans.get(i);
            if (sa.span().end() > textStart) {
              found.add(sa.box_());
            }
          }
        }
      }
      if (!matchedAny) {
        break;
      }
    }

    if (matchedLen < totalLen * warnCoverage && matchedLen < totalLen * failCoverage) {
      return List.of();
    }
    return sortAndDedup(found);
  }

  /** Rust {@code partition_point}: first index where {@code (v < target)} (le=false) or {@code (v <= target)} (le=true) is false. */
  private static int partitionPoint(long[] values, long target, boolean le) {
    int lo = 0;
    int hi = values.length;
    while (lo < hi) {
      int mid = (lo + hi) >>> 1;
      boolean pred = le ? values[mid] <= target : values[mid] < target;
      if (pred) {
        lo = mid + 1;
      } else {
        hi = mid;
      }
    }
    return lo;
  }
}
