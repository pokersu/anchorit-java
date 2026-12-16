package com.ancorit.core;

/**
 * A source unit aligned to a UTF-8 byte range in the derived text.
 *
 * @param unit     the source text unit (carries its {@link Location})
 * @param start    half-open start byte offset in the derived text
 * @param end      half-open end byte offset in the derived text
 * @param score    alignment score
 * @param coverage fraction of the unit's normalized length that matched exactly
 */
public record AlignedSpan(TextUnit unit, long start, long end, int score, double coverage) {}
