package com.ancorit.core.alignment;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class SeqSmithTest {

  private static final String ALPHABET = "abcd";

  @Test
  void encodeDecodeRoundtrip() {
    byte[] enc = SeqSmith.encode("cabd", ALPHABET);
    assertArrayEquals(new byte[] {2, 0, 1, 3}, enc);
    assertEquals("cabd", SeqSmith.decode(enc, ALPHABET));
  }

  @Test
  void encodeRejectsUnknownChar() {
    assertThrows(IllegalArgumentException.class, () -> SeqSmith.encode("abz", ALPHABET));
  }

  @Test
  void scoreMatrix() {
    int[][] m = SeqSmith.makeScoreMatrix(ALPHABET, 2, -1);
    assertEquals(2, m[0][0]);
    assertEquals(-1, m[0][1]);
    assertEquals(2, m[3][3]);
  }

  @Test
  void scoreMatrixAmbiguous() {
    int[][] m = SeqSmith.makeScoreMatrixWithAmbiguous("abn", 2, -1, "n", 0);
    // row/col for 'n' is index 2 -> all 0
    assertEquals(0, m[2][0]);
    assertEquals(0, m[0][2]);
    assertEquals(2, m[0][0]);
  }

  @Test
  void generateCigar() {
    // global("acgt","agt") -> Match(1) BGap(1) Match(2)
    byte[] a = SeqSmith.encode("acgt", "acgt");
    byte[] b = SeqSmith.encode("agt", "acgt");
    Alignment aln = SeqSmith.globalAlign(a, b, SeqSmith.makeScoreMatrix("acgt", 1, -1), -2, -2);
    assertEquals("1M1D2M", SeqSmith.generateCigar(aln));
  }

  @Test
  void formatAscii() {
    byte[] a = SeqSmith.encode("acgt", "acgt");
    byte[] b = SeqSmith.encode("agt", "acgt");
    Alignment aln = SeqSmith.globalAlign(a, b, SeqSmith.makeScoreMatrix("acgt", 1, -1), -2, -2);
    String[] ascii = SeqSmith.formatAlignmentAscii(a, b, aln.fragments(), "acgt");
    assertEquals("acgt", ascii[0]);
    assertEquals("a-gt", ascii[1]);
  }

  @Test
  void emptySequencesThrow() {
    assertThrows(
        IllegalArgumentException.class,
        () -> SeqSmith.localAlign(new byte[0], SeqSmith.encode("abc", "abc"), new int[0][0], -2, -2));
  }
}
