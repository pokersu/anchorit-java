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
 *
 * <p>ASCII sequences use the dense byte matrix (1:1 with the original); non-ASCII
 * sequences switch to Unicode code points with rule scoring.
 */
public final class Resolver {

  private static final String MASK_ALPHABET = TextNormalizer.ALIGN_ALPHABET_STRICT + "#";
  private static final int MASK_BYTE = MASK_ALPHABET.length() - 1;
  private static final int SPACE_BYTE = TextNormalizer.ALIGN_ALPHABET_STRICT.indexOf(' ');

  /** Mask sentinel for Unicode sequences (far above any Unicode code point). */
  private static final int MASK_CP = Integer.MAX_VALUE;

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

  /** Dual-path alignment sequence: ASCII bytes or Unicode code points. */
  private static final class RSeq {
    final boolean ascii;
    final byte[] bytes; // ascii: encoded over the reduced alphabet
    final int[] cps; // unicode: code points

    RSeq(boolean ascii, byte[] bytes, int[] cps) {
      this.ascii = ascii;
      this.bytes = bytes;
      this.cps = cps;
    }

    static RSeq of(NormalizedText nt) {
      return nt.isAsciiOnly() ? new RSeq(true, nt.bytes(), null) : new RSeq(false, null, nt.codepoints());
    }

    int len() {
      return ascii ? bytes.length : cps.length;
    }

    boolean allMasked() {
      if (ascii) {
        for (byte b : bytes) {
          if (b != MASK_BYTE) {
            return false;
          }
        }
        return true;
      }
      for (int cp : cps) {
        if (cp != MASK_CP) {
          return false;
        }
      }
      return true;
    }

    void maskRange(int start, int len) {
      if (ascii) {
        for (int i = start; i < start + len; i++) {
          bytes[i] = (byte) MASK_BYTE;
        }
      } else {
        for (int i = start; i < start + len; i++) {
          cps[i] = MASK_CP;
        }
      }
    }

    boolean isSpace(int i) {
      return ascii ? bytes[i] == SPACE_BYTE : cps[i] == ' ';
    }

    int[] asCodepoints() {
      if (ascii) {
        int[] out = new int[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
          int b = bytes[i] & 0xFF;
          out[i] = b == MASK_BYTE ? MASK_CP : TextNormalizer.ALIGN_ALPHABET_STRICT.charAt(b);
        }
        return out;
      }
      return cps;
    }
  }

  private static Alignment localAlignRseq(RSeq text, RSeq query) {
    if (text.ascii && query.ascii) {
      return SeqSmith.localAlign(text.bytes, query.bytes, SCORE_MATRIX, GAP_OPEN, GAP_EXTEND);
    }
    return SeqSmith.localAlignUnicodeMasked(
        text.asCodepoints(), query.asCodepoints(), GAP_OPEN, GAP_EXTEND);
  }

  /**
   * Rust {@code found.sort_by_cached_key(|l| encode_location(l)); found.dedup();}:
   * sort by compact location encoding (stable), then drop adjacent duplicates.
   */
  private static List<Location> sortAndDedup(List<Location> found) {
    List<Location> sorted = new ArrayList<>(found);
    sorted.sort(Comparator.comparing(Locations::encode));
    List<Location> out = new ArrayList<>();
    for (Location l : sorted) {
      if (out.isEmpty() || !out.get(out.size() - 1).equals(l)) {
        out.add(l);
      }
    }
    return out;
  }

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
    String clean = TextNormalizer.rustTrim(quote);
    if (clean.isEmpty()) {
      return List.of();
    }
    NormalizedText normQuote = TextNormalizer.strict(clean, true);
    if (normQuote.length() == 0) {
      return List.of();
    }

    RSeq textSeq = RSeq.of(normText);
    RSeq current = RSeq.of(normQuote);
    int totalLen = current.len();

    List<Location> found = new ArrayList<>();
    int matchedLen = 0;

    for (int iter = 0; iter < 10; iter++) {
      if (current.allMasked()) {
        break;
      }
      Alignment aln = localAlignRseq(textSeq, current);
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
    return sortAndDedup(found);
  }

  private static int processAlignment(
      Alignment aln,
      NormalizedText normText,
      List<ValidationSpan> validationMap,
      RSeq current,
      List<Location> found) {
    int matched = 0;
    for (Fragment f : aln.fragments()) {
      if (f.type() == FragmentType.BGap) {
        continue; // consumes A (reference) only; query index does not advance
      }
      current.maskRange(f.bStart(), f.len());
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
    String clean = TextNormalizer.rustTrim(quote);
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

    RSeq textSeq = RSeq.of(normText);
    RSeq current = RSeq.of(normQuote);
    int totalLen = current.len();
    int matchedLen = 0;

    for (int iter = 0; iter < 10; iter++) {
      if (current.allMasked()) {
        break;
      }
      Alignment aln = localAlignRseq(textSeq, current);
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

  // ---------------------------------------------------------------------
  // locate_quote_span
  // ---------------------------------------------------------------------

  public static Span locateQuoteSpan(String text, String quote) {
    return locateQuoteSpan(text, quote, MIN_SCORE, WARN_COVERAGE, FAIL_COVERAGE);
  }

  public static Span locateQuoteSpan(
      String text, String quote, int minScore, double warnCoverage, double failCoverage) {
    String clean = TextNormalizer.rustTrim(quote);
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

    Alignment aln = localAlignRseq(RSeq.of(normText), RSeq.of(normQuote));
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
    String clean = TextNormalizer.rustTrim(quote);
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

    RSeq textSeq = RSeq.of(normText);
    RSeq current = RSeq.of(normQuote);
    int totalLen = current.len();

    List<Location> found = new ArrayList<>();
    int matchedLen = 0;

    for (int iter = 0; iter < 10; iter++) {
      if (current.allMasked()) {
        break;
      }
      Alignment aln = localAlignRseq(textSeq, current);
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
    return sortAndDedup(found);
  }
}
