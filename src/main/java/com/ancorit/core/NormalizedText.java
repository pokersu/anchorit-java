package com.ancorit.core;

/**
 * The result of normalizing a source string for alignment, matching anchorite's
 * {@code normalize_strict}/{@code normalize_loose} return shape: a normalized
 * code-point sequence plus a source-offset map.
 *
 * <p>ASCII-only sequences can be encoded over the reduced alphabet via
 * {@link #bytes()} for the dense byte matrix; mixed/non-ASCII sequences are
 * aligned as Unicode code points with rule scoring.
 *
 * @param codepoints normalized code-point sequence
 * @param sourceMap  maps each code-point index back to its source offset; length is
 *                   {@code codepoints.length + 1}, with a sentinel at the last position
 * @param alphabet   the alphabet used for ASCII encoding
 */
public record NormalizedText(int[] codepoints, int[] sourceMap, String alphabet) {

  public int length() {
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

  /** Encode over the reduced alphabet; callers must have verified {@link #isAsciiOnly()}. */
  public byte[] bytes() {
    byte[] out = new byte[codepoints.length];
    for (int i = 0; i < codepoints.length; i++) {
      int idx = alphabet.indexOf((char) codepoints[i]);
      if (idx < 0) {
        throw new IllegalArgumentException(
            "code point U+" + Integer.toHexString(codepoints[i]) + " not in alphabet");
      }
      out[i] = (byte) idx;
    }
    return out;
  }

  public int sourceStart(int normalizedIndex) {
    return sourceMap[normalizedIndex];
  }

  public int sourceEnd(int normalizedIndex) {
    return sourceMap[normalizedIndex];
  }

  /** Decoded normalized text (convenience). */
  public String text() {
    return new String(codepoints, 0, codepoints.length);
  }
}
