package com.ancorit.core;

/**
 * A source {@link TextUnit} that has been aligned to a character range in the
 * derived text.
 *
 * @param unit     the source text unit (carries its {@link Location})
 * @param start    half-open start offset in the derived text
 * @param end      half-open end offset in the derived text
 * @param score    alignment score
 * @param coverage fraction of the unit's normalized length that matched exactly
 */
public record AlignedSpan(TextUnit unit, int start, int end, int score, double coverage) {

  public Location location() {
    return unit.location();
  }
}
