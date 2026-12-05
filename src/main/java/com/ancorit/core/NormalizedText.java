package com.ancorit.core;

import com.ancorit.core.alignment.SeqSmith;

/**
 * The result of normalizing a source string for alignment, matching anchorite's
 * {@code normalize_strict}/{@code normalize_loose} return shape: an encoded byte
 * sequence plus a source-offset map.
 *
 * @param bytes     encoded over the reduced alphabet (via {@link SeqSmith#encode})
 * @param sourceMap maps each byte index back to its source offset; length is
 *                  {@code bytes.length + 1}, with a sentinel {@code source.length()}
 *                  at the last position
 * @param alphabet  the alphabet used for encoding
 */
public record NormalizedText(byte[] bytes, int[] sourceMap, String alphabet) {

  public int length() {
    return bytes.length;
  }

  public int sourceStart(int normalizedIndex) {
    return sourceMap[normalizedIndex];
  }

  public int sourceEnd(int normalizedIndex) {
    return sourceMap[normalizedIndex];
  }

  /** Decoded normalized text (convenience; the raw form is {@link #bytes}). */
  public String text() {
    return SeqSmith.decode(bytes, alphabet);
  }
}
