package com.ancorit.core.alignment;

/**
 * Alignment statistics, matching seq-smith's {@code AlignmentStats} field-for-field.
 */
public record AlignmentStats(
    int numExactMatches,
    int numPositiveMismatches,
    int numNegativeMismatches,
    int numAGaps,
    int numBGaps) {

  public static final AlignmentStats ZERO = new AlignmentStats(0, 0, 0, 0, 0);

  /** Total aligned length (seq-smith's {@code len} getter). */
  public int len() {
    return numExactMatches + numPositiveMismatches + numNegativeMismatches + numAGaps + numBGaps;
  }
}
