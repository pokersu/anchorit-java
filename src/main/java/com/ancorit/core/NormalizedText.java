package com.ancorit.core;

/**
 * The result of normalizing a source string for alignment, matching Rust
 * {@code NormalizedText}: a normalized code-point sequence plus a source
 * UTF-8 byte-offset map.
 *
 * @param codepoints normalized code-point sequence
 * @param sourceMap  maps each code-point index back to its source UTF-8 byte offset;
 *                   length is {@code codepoints.length + 1}, with a sentinel at the last position
 * @param alphabet   the alphabet used for ASCII encoding
 */
public record NormalizedText(int[] codepoints, long[] sourceMap, String alphabet) {

  public int len() {
    return codepoints.length;
  }

  public boolean isEmpty() {
    return codepoints.length == 0;
  }

  /** True when every normalized code point is ASCII, so the dense byte matrix applies. */
  public boolean isAsciiOnly() {
    for (int cp : codepoints) {
      if (cp > 0x7F) {
        return false;
      }
    }
    return true;
  }

  public long sourceStart(int normalizedIndex) {
    return sourceMap[normalizedIndex];
  }

  public long sourceEnd(int normalizedIndex) {
    return sourceMap[normalizedIndex];
  }

  /** Decoded normalized text (convenience). */
  public String text() {
    return new String(codepoints, 0, codepoints.length);
  }
}
