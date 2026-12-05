package com.ancorit.core.alignment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Golden tests cross-checked against seq-smith 0.6.0 (the Rust implementation
 * anchorite uses). Each expected score/fragments/stats was produced by running
 * {@code seq_smith.<fn>(encode(a), encode(b), make_score_matrix(alphabet, m, x), go, ge)}.
 */
class SeqSmithGoldenTest {

  private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789 ";

  @Test
  void localExactMismatch() {
    // (3, [Match(0,0,5)], stats=[4,0,1,0,0])
    Alignment aln = local("hello", "hallo", 1, -1, -2, -2);
    assertAlignment(aln, 3, List.of(f(0, 0, 5)), 4, 0, 1, 0, 0);
  }

  @Test
  void localAffineGapParamsStillPreferMismatch() {
    Alignment aln = local("hello", "hallo", 1, -1, -3, -1);
    assertAlignment(aln, 3, List.of(f(0, 0, 5)), 4, 0, 1, 0, 0);
  }

  @Test
  void localDropsFlankingNoise() {
    Alignment aln = local("xxhelloyy", "hello", 1, -1, -2, -2);
    assertAlignment(aln, 5, List.of(f(2, 0, 5)), 5, 0, 0, 0, 0);
  }

  @Test
  void globalProducesGapFragment() {
    // (1, [Match(0,0,1), BGap(1,1,1), Match(2,1,2)], stats=[3,0,0,0,1])
    Alignment aln = global("acgt", "agt", 1, -1, -2, -2);
    assertAlignment(
        aln,
        1,
        List.of(f(0, 0, 1), new Fragment(FragmentType.BGap, 1, 1, 1), f(2, 1, 2)),
        3, 0, 0, 0, 1);
  }

  @Test
  void localGlobal() {
    Alignment aln = localGlobal("xxhelloyy", "hello", 1, -1, -2, -2);
    assertAlignment(aln, 5, List.of(f(2, 0, 5)), 5, 0, 0, 0, 0);
  }

  @Test
  void overlap() {
    Alignment aln = overlap("abcdef", "cdefgh", 1, -1, -2, -2);
    assertAlignment(aln, 4, List.of(f(2, 0, 4)), 4, 0, 0, 0, 0);
  }

  @Test
  void localGapWhenCheap() {
    // (5, [Match(0,0,1), BGap(1,1,1), Match(2,1,2)], stats=[3,0,0,0,1])
    Alignment aln = local("acgt", "agt", 2, -1, -1, -1);
    assertAlignment(
        aln,
        5,
        List.of(f(0, 0, 1), new Fragment(FragmentType.BGap, 1, 1, 1), f(2, 1, 2)),
        3, 0, 0, 0, 1);
  }

  private static Fragment f(int a, int b, int len) {
    return new Fragment(FragmentType.Match, a, b, len);
  }

  private static Alignment local(String a, String b, int m, int x, int go, int ge) {
    return SeqSmith.localAlign(enc(a), enc(b), SeqSmith.makeScoreMatrix(ALPHABET, m, x), go, ge);
  }

  private static Alignment global(String a, String b, int m, int x, int go, int ge) {
    return SeqSmith.globalAlign(enc(a), enc(b), SeqSmith.makeScoreMatrix(ALPHABET, m, x), go, ge);
  }

  private static Alignment localGlobal(String a, String b, int m, int x, int go, int ge) {
    return SeqSmith.localGlobalAlign(enc(a), enc(b), SeqSmith.makeScoreMatrix(ALPHABET, m, x), go, ge);
  }

  private static Alignment overlap(String a, String b, int m, int x, int go, int ge) {
    return SeqSmith.overlapAlign(enc(a), enc(b), SeqSmith.makeScoreMatrix(ALPHABET, m, x), go, ge);
  }

  private static byte[] enc(String s) {
    return SeqSmith.encode(s, ALPHABET);
  }

  private static void assertAlignment(
      Alignment aln,
      int score,
      List<Fragment> fragments,
      int exact,
      int pos,
      int neg,
      int aGaps,
      int bGaps) {
    assertEquals(score, aln.score(), "score");
    assertEquals(fragments, aln.fragments(), "fragments");
    assertEquals(
        new AlignmentStats(exact, pos, neg, aGaps, bGaps), aln.stats(), "stats");
  }
}
