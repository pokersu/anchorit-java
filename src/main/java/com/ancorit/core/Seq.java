package com.ancorit.core;

import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.SeqSmith;
import java.util.Arrays;
import java.util.List;

/**
 * A normalized sequence pre-encoded for the dense ASCII or Unicode alignment
 * path — the Java counterpart of anchorit-rs {@code sequence::Seq}.
 *
 * <p>All-ASCII normalized text is stored as alphabet indices (compact byte
 * path); any non-ASCII code point switches the whole sequence to raw code
 * points with rule scoring. Masking uses a sentinel for iterated quote
 * alignment.
 */
public final class Seq {

  private static final int MASK_BYTE = TextNormalizer.ALIGN_ALPHABET_STRICT.length();
  private static final int SPACE_BYTE = TextNormalizer.ALIGN_ALPHABET_STRICT.indexOf(' ');
  // Same bit pattern as Rust u32::MAX; valid code points are 0..0x10FFFF.
  private static final int MASK_CP = -1;

  private static final int[][] MASK_MATRIX = makeMaskMatrix();

  private final boolean ascii;
  private final byte[] bytes;
  private final int[] cps;

  private Seq(boolean ascii, byte[] bytes, int[] cps) {
    this.ascii = ascii;
    this.bytes = bytes;
    this.cps = cps;
  }

  private static int[][] makeMaskMatrix() {
    String alphabet = TextNormalizer.ALIGN_ALPHABET_STRICT + "#";
    int[][] m = SeqSmith.makeScoreMatrix(alphabet, 1, -1);
    int mask = alphabet.length() - 1;
    for (int i = 0; i < m.length; i++) {
      m[mask][i] = -100;
      m[i][mask] = -100;
    }
    return m;
  }

  /** Build from normalized chars (all ASCII -> alphabet bytes, else code points). */
  public static Seq fromChars(int[] chars) {
    for (int c : chars) {
      if (c < 0 || c >= 0x80) {
        return new Seq(false, null, Arrays.copyOf(chars, chars.length));
      }
    }
    return new Seq(true, SeqSmith.encodeChars(chars, TextNormalizer.ALIGN_ALPHABET_STRICT), null);
  }

  /** Build from normalized code points (all ASCII -> alphabet bytes, else kept as-is). */
  public static Seq fromCps(int[] cps) {
    for (int c : cps) {
      if (c < 0 || c >= 0x80) {
        return new Seq(false, null, Arrays.copyOf(cps, cps.length));
      }
    }
    byte[] out = new byte[cps.length];
    for (int i = 0; i < cps.length; i++) {
      int c = cps[i];
      int v = c >= 0 ? TextNormalizer.ALIGN_ALPHABET_STRICT.indexOf((char) c) : -1;
      if (v < 0) {
        throw new IllegalArgumentException(
            "character '" + new String(Character.toChars(cps[i])) + "' not in alphabet");
      }
      out[i] = (byte) v;
    }
    return new Seq(true, out, null);
  }

  public int len() {
    return ascii ? bytes.length : cps.length;
  }

  public boolean isEmpty() {
    return len() == 0;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (!(o instanceof Seq other)) {
      return false;
    }
    if (ascii != other.ascii) {
      return false;
    }
    return ascii ? Arrays.equals(bytes, other.bytes) : Arrays.equals(cps, other.cps);
  }

  @Override
  public int hashCode() {
    return 31 * Boolean.hashCode(ascii) + (ascii ? Arrays.hashCode(bytes) : Arrays.hashCode(cps));
  }

  /** Mirrors Rust {@code #[derive(Clone)]}. */
  public Seq clone() {
    return ascii
        ? new Seq(true, Arrays.copyOf(bytes, bytes.length), null)
        : new Seq(false, null, Arrays.copyOf(cps, cps.length));
  }

  public Seq slice(int start, int end) {
    int n = len();
    if (start < 0 || end < start || end > n) {
      throw new IndexOutOfBoundsException("slice [" + start + ", " + end + ") of " + n);
    }
    if (ascii) {
      return new Seq(true, Arrays.copyOfRange(bytes, start, end), null);
    }
    return new Seq(false, null, Arrays.copyOfRange(cps, start, end));
  }

  public boolean allMasked() {
    if (ascii) {
      for (byte b : bytes) {
        if ((b & 0xFF) != MASK_BYTE) {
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

  public void maskRange(int start, int len) {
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

  public boolean isSpace(int i) {
    return ascii ? (bytes[i] & 0xFF) == SPACE_BYTE : cps[i] == ' ';
  }

  /** Internal view as code points (ASCII alphabet bytes expanded, mask -> sentinel). */
  int[] asCp() {
    if (!ascii) {
      return Arrays.copyOf(cps, cps.length);
    }
    int[] out = new int[bytes.length];
    for (int i = 0; i < bytes.length; i++) {
      int b = bytes[i] & 0xFF;
      out[i] = b == MASK_BYTE ? MASK_CP : TextNormalizer.ALIGN_ALPHABET_STRICT.charAt(b);
    }
    return out;
  }

  /** Local alignment; {@code masked} selects the quote-resolution scoring (masked = -100). */
  public static Alignment localAlign(Seq a, Seq b, boolean masked, int gapOpen, int gapExtend) {
    if (a.ascii && b.ascii) {
      int[][] matrix = masked ? MASK_MATRIX : TextNormalizer.SCORE_MATRIX_STRICT;
      return SeqSmith.localAlign(a.bytes, b.bytes, matrix, gapOpen, gapExtend);
    }
    int[] x = a.asCp();
    int[] y = b.asCp();
    return masked
        ? SeqSmith.localAlignUnicodeMasked(x, y, gapOpen, gapExtend)
        : SeqSmith.localAlignUnicode(x, y, gapOpen, gapExtend);
  }

  /** Local-global alignment (whole-span alignment phase). */
  public static Alignment localGlobalAlign(Seq a, Seq b, int gapOpen, int gapExtend) {
    if (a.ascii && b.ascii) {
      return SeqSmith.localGlobalAlign(
          a.bytes, b.bytes, TextNormalizer.SCORE_MATRIX_STRICT, gapOpen, gapExtend);
    }
    return SeqSmith.localGlobalAlignUnicode(a.asCp(), b.asCp(), gapOpen, gapExtend);
  }

  /** Top-k ungapped local alignments (first-iteration candidate search). */
  public static List<Alignment> topKUngapped(Seq a, Seq b, int k) {
    if (a.ascii && b.ascii) {
      return SeqSmith.topKUngappedLocalAlign(
          a.bytes, b.bytes, TextNormalizer.SCORE_MATRIX_STRICT, k, false, false);
    }
    return SeqSmith.topKUngappedLocalAlignUnicode(a.asCp(), b.asCp(), k, false, false);
  }
}
