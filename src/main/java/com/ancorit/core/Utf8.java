package com.ancorit.core;

/**
 * UTF-8 byte-offset helpers matching Rust's {@code str} indexing semantics.
 *
 * <p>All source/text offsets exposed by the core are UTF-8 byte offsets, like
 * the Rust implementation. Java strings are indexed by UTF-16 code units, so
 * conversions are centralized here.
 */
final class Utf8 {

  private Utf8() {}

  /** UTF-8 byte offset of every UTF-16 char boundary in {@code s}. */
  static long[] byteOffsets(String s) {
    int n = s.length();
    long[] off = new long[n + 1];
    long bytes = 0;
    int i = 0;
    while (i < n) {
      off[i] = bytes;
      int cp = s.codePointAt(i);
      int cc = Character.charCount(cp);
      if (cc == 2) {
        off[i + 1] = bytes;
      }
      bytes += utf8Len(cp);
      i += cc;
    }
    off[n] = bytes;
    return off;
  }

  static int utf8Len(int cp) {
    if (cp <= 0x7F) {
      return 1;
    }
    if (cp <= 0x7FF) {
      return 2;
    }
    if (cp <= 0xFFFF) {
      return 3;
    }
    return 4;
  }

  static long byteLength(String s) {
    return byteOffsets(s)[s.length()];
  }

  /** Char index for a UTF-8 byte offset; throws if {@code byteOffset} is not a char boundary. */
  static int charIndexAtByteOffset(String s, long byteOffset) {
    long[] off = byteOffsets(s);
    long len = off[s.length()];
    if (byteOffset < 0 || byteOffset > len) {
      throw new IllegalArgumentException(
          "byte index " + byteOffset + " out of bounds of length " + len);
    }
    int n = s.length();
    int i = 0;
    while (i <= n) {
      if (off[i] == byteOffset) {
        return i;
      }
      if (i == n) {
        break;
      }
      int cp = s.codePointAt(i);
      i += Character.charCount(cp);
    }
    throw new IllegalArgumentException(
        "byte index " + byteOffset + " is not a char boundary");
  }

  /** Rust {@code s[..byteOffset].chars().count()} (requires a char boundary). */
  static long charCountPrefixAtByteOffset(String s, long byteOffset) {
    int ci = charIndexAtByteOffset(s, byteOffset);
    return s.codePointCount(0, ci);
  }

  /** Rust {@code &s[start..end]} with UTF-8 byte offsets; throws on invalid boundaries. */
  static String sliceBytes(String s, long start, long end) {
    int ci = charIndexAtByteOffset(s, start);
    int cj = charIndexAtByteOffset(s, end);
    if (ci > cj) {
      throw new IllegalArgumentException("slice start " + start + " > end " + end);
    }
    return s.substring(ci, cj);
  }
}
