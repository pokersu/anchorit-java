package com.ancorit.core;

import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.Fragment;
import com.ancorit.core.alignment.FragmentType;
import com.ancorit.core.alignment.SeqSmith;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves verbatim quotes back to source locations using the shared fuzzy
 * Smith-Waterman pipeline — the Java port of anchorite's {@code resolve},
 * {@code resolve_quote}, {@code is_quote_grounded}, and {@code locate_quote_span}.
 */
public final class Resolver {

  private static final String MASK_ALPHABET = TextNormalizer.ALIGN_ALPHABET_STRICT + "#";
  private static final int MASK_BYTE = MASK_ALPHABET.length() - 1;
  private static final int SPACE_BYTE = TextNormalizer.ALIGN_ALPHABET_STRICT.indexOf(' ');

  private static final int[][] SCORE_MATRIX;

  static {
    SCORE_MATRIX = SeqSmith.makeScoreMatrix(MASK_ALPHABET, 1, -1);
    for (int i = 0; i < SCORE_MATRIX.length; i++) {
      SCORE_MATRIX[MASK_BYTE][i] = -100;
      SCORE_MATRIX[i][MASK_BYTE] = -100;
    }
  }

  private static final int GAP_OPEN = -2;
  private static final int GAP_EXTEND = -2;
  private static final int MIN_SCORE = 15;
  private static final double WARN_COVERAGE = 0.5;
  private static final double FAIL_COVERAGE = 0.3;

  private Resolver() {}

  // ---------------------------------------------------------------------
  // resolve (annotated markdown -> quote -> locations)
  // ---------------------------------------------------------------------

  public static Map<String, List<Location>> resolve(String annotatedMd, List<String> quotes) {
    StrippedMarkdown stripped = Stripper.strip(annotatedMd);
    NormalizedText normText = TextNormalizer.strict(stripped.plainText(), true);
    Map<String, List<Location>> result = new HashMap<>();
    for (String quote : quotes) {
      result.put(quote, fuzzyResolveQuote(normText, stripped.validationMap(), quote));
    }
    return result;
  }

  private static List<Location> fuzzyResolveQuote(
      NormalizedText normText, List<ValidationSpan> validationMap, String quote) {
    String clean = quote.strip();
    if (clean.isEmpty()) {
      return List.of();
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.length() == 0) {
      return List.of();
    }

    List<Location> found = new ArrayList<>();
    byte[] current = normQuote.bytes().clone();
    int matchedLen = 0;
    int totalLen = current.length;

    for (int iter = 0; iter < 10; iter++) {
      if (allMasked(current)) {
        break;
      }
      Alignment aln =
          SeqSmith.localAlign(normText.bytes(), current, SCORE_MATRIX, GAP_OPEN, GAP_EXTEND);
      if (aln.score() < MIN_SCORE) {
        break;
      }
      int matched = processAlignment(aln, normText, validationMap, current, found);
      if (matched == 0) {
        break;
      }
      matchedLen += matched;
    }

    if (matchedLen < totalLen * WARN_COVERAGE) {
      if (matchedLen < totalLen * FAIL_COVERAGE) {
        return List.of();
      }
    }
    return found.stream().distinct().sorted(Comparator.comparing(Object::toString)).toList();
  }

  private static boolean allMasked(byte[] b) {
    for (byte x : b) {
      if (x != MASK_BYTE) {
        return false;
      }
    }
    return true;
  }

  private static int processAlignment(
      Alignment aln,
      NormalizedText normText,
      List<ValidationSpan> validationMap,
      byte[] current,
      List<Location> found) {
    int matched = 0;
    for (Fragment f : aln.fragments()) {
      if (f.type() == FragmentType.BGap) {
        continue; // consumes A (reference) only; query index does not advance
      }
      for (int i = f.bStart(); i < f.bStart() + f.len(); i++) {
        current[i] = (byte) MASK_BYTE;
      }
      if (f.type() == FragmentType.Match) {
        collectOverlapping(
            normText.sourceStart(f.aStart()),
            normText.sourceEnd(f.aStart() + f.len()),
            validationMap,
            found);
        matched += f.len();
      } else { // AGap consumes query too
        matched += f.len();
      }
    }
    return matched;
  }

  private static void collectOverlapping(
      int textStart, int textEnd, List<ValidationSpan> validationMap, List<Location> found) {
    for (ValidationSpan v : validationMap) {
      if (v.start() >= textEnd) {
        break;
      }
      if (v.end() > textStart) {
        found.add(v.location());
      }
    }
  }

  // ---------------------------------------------------------------------
  // is_quote_grounded
  // ---------------------------------------------------------------------

  public static boolean isQuoteGrounded(String text, String quote) {
    return isQuoteGrounded(text, quote, MIN_SCORE, FAIL_COVERAGE);
  }

  public static boolean isQuoteGrounded(String text, String quote, int minScore, double failCoverage) {
    String clean = quote.strip();
    if (clean.isEmpty()) {
      return false;
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.length() == 0) {
      return false;
    }
    NormalizedText normText = TextNormalizer.strict(text, true);
    if (normText.length() == 0) {
      return false;
    }

    byte[] current = normQuote.bytes().clone();
    int matchedLen = 0;
    int totalLen = current.length;
    for (int iter = 0; iter < 10; iter++) {
      if (allMasked(current)) {
        break;
      }
      Alignment aln =
          SeqSmith.localAlign(normText.bytes(), current, SCORE_MATRIX, GAP_OPEN, GAP_EXTEND);
      int qStart = aln.bStart();
      int qEnd = aln.bEnd();
      if (aln.score() < minScore || qStart >= qEnd) {
        break;
      }
      for (int j = qStart; j < qEnd; j++) {
        current[j] = (byte) MASK_BYTE;
      }
      matchedLen += qEnd - qStart;
    }
    return matchedLen >= totalLen * failCoverage;
  }

  // ---------------------------------------------------------------------
  // locate_quote_span
  // ---------------------------------------------------------------------

  public static Span locateQuoteSpan(String text, String quote) {
    return locateQuoteSpan(text, quote, MIN_SCORE, WARN_COVERAGE, FAIL_COVERAGE);
  }

  public static Span locateQuoteSpan(
      String text, String quote, int minScore, double warnCoverage, double failCoverage) {
    String clean = quote.strip();
    if (clean.isEmpty()) {
      return null;
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.length() == 0) {
      return null;
    }
    NormalizedText normText = TextNormalizer.strict(text, true);
    if (normText.length() == 0) {
      return null;
    }

    Alignment aln =
        SeqSmith.localAlign(normText.bytes(), normQuote.bytes(), SCORE_MATRIX, GAP_OPEN, GAP_EXTEND);
    int refStart = aln.aStart();
    int refEnd = aln.aEnd();
    if (aln.score() < minScore || refStart >= refEnd) {
      return null;
    }
    int qStart = aln.bStart();
    int qEnd = aln.bEnd();
    int matchedLen = qEnd - qStart;
    int totalLen = normQuote.length();
    if (matchedLen < totalLen * warnCoverage && matchedLen < totalLen * failCoverage) {
      return null;
    }
    return new Span(normText.sourceStart(refStart), normText.sourceEnd(refEnd));
  }

  // ---------------------------------------------------------------------
  // resolve_quote (spans variant)
  // ---------------------------------------------------------------------

  public static List<Location> resolveQuote(
      String markdown, List<SpanAnchor> spans, String quote) {
    return resolveQuote(markdown, spans, quote, MIN_SCORE, WARN_COVERAGE, FAIL_COVERAGE);
  }

  public static List<Location> resolveQuote(
      String markdown,
      List<SpanAnchor> spans,
      String quote,
      int minScore,
      double warnCoverage,
      double failCoverage) {
    String clean = quote.strip();
    if (clean.isEmpty()) {
      return List.of();
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.length() == 0) {
      return List.of();
    }
    NormalizedText normText = TextNormalizer.strict(markdown, true);

    List<SpanAnchor> sortedSpans = new ArrayList<>(spans);
    sortedSpans.sort(Comparator.comparingInt(s -> s.span().start()));

    List<Location> found = new ArrayList<>();
    byte[] current = normQuote.bytes().clone();
    int matchedLen = 0;
    int totalLen = current.length;

    for (int iter = 0; iter < 10; iter++) {
      if (allMasked(current)) {
        break;
      }
      Alignment aln =
          SeqSmith.localAlign(normText.bytes(), current, SCORE_MATRIX, GAP_OPEN, GAP_EXTEND);
      if (aln.score() < minScore) {
        break;
      }
      boolean matchedAny = false;
      for (Fragment f : aln.fragments()) {
        if (f.type() == FragmentType.BGap) {
          continue;
        }
        for (int j = f.bStart(); j < f.bStart() + f.len(); j++) {
          current[j] = (byte) MASK_BYTE;
        }
        matchedLen += f.len();
        matchedAny = true;
        if (f.type() == FragmentType.Match) {
          int ms = f.aStart();
          int me = f.aStart() + f.len();
          while (ms < me && normText.bytes()[ms] == SPACE_BYTE) {
            ms++;
          }
          while (me > ms && normText.bytes()[me - 1] == SPACE_BYTE) {
            me--;
          }
          if (ms >= me) {
            continue;
          }
          int textStart = normText.sourceStart(ms);
          int textEnd = normText.sourceEnd(me);
          for (SpanAnchor sa : sortedSpans) {
            if (sa.span().end() > textStart && sa.span().start() < textEnd) {
              found.add(sa.box());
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
    return found.stream().distinct().sorted(Comparator.comparing(Object::toString)).toList();
  }
}
