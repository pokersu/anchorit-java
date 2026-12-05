package com.ancorit.core.alignment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Additional golden tests for affine-gap (open != extend) and multi-gap cases. */
class SeqSmithMoreGoldenTest {

  private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789 ";

  @Test
  void localAffineGapOpenNotEqualExtend() {
    // seq-smith: (4, [Match(2,1,2)]) — gap open=-3 is too expensive, drops prefix
    Alignment aln = local("acgt", "agt", 2, -1, -3, -1);
    assertAlignment(aln, 4, List.of(m(2, 1, 2)), 2, 0, 0, 0, 0);
  }

  @Test
  void localMismatchInMiddle() {
    // "abcdef" vs "axcdef": one mismatch in the middle
    Alignment aln = local("abcdef", "axcdef", 1, -1, -3, -1);
    assertAlignment(aln, 4, List.of(m(0, 0, 6)), 5, 0, 1, 0, 0);
  }

  @Test
  void globalMismatchInMiddle() {
    Alignment aln = global("abcdef", "axcdef", 1, -1, -2, -1);
    assertAlignment(aln, 4, List.of(m(0, 0, 6)), 5, 0, 1, 0, 0);
  }

  @Test
  void globalLeadingGapInReference() {
    // "abc" vs "xyzabc": 3 leading AGap (gap in A) then match
    Alignment aln = global("abc", "xyzabc", 1, -1, -2, -1);
    assertAlignment(
        aln, -1, List.of(new Fragment(FragmentType.AGap, 0, 0, 3), m(0, 3, 3)), 3, 0, 0, 3, 0);
  }

  @Test
  void localGlobalSkipsLeadingNoise() {
    Alignment aln = localGlobal("xyzabc", "abc", 1, -1, -2, -1);
    assertAlignment(aln, 3, List.of(m(3, 0, 3)), 3, 0, 0, 0, 0);
  }

  @Test
  void overlapAlignsSharedSuffixPrefix() {
    Alignment aln = overlap("abcdef", "defxyz", 1, -1, -2, -1);
    assertAlignment(aln, 3, List.of(m(3, 0, 3)), 3, 0, 0, 0, 0);
  }

  @Test
  void localPrefersLongerMatchOverEarlier() {
    // "aaaa" vs "aaab": best is the 3-char run at offset 1 (tie-broken by score)
    Alignment aln = local("aaaa", "aaab", 1, -1, -2, -1);
    assertAlignment(aln, 3, List.of(m(1, 0, 3)), 3, 0, 0, 0, 0);
  }

  @Test
  void globalExactMatch() {
    Alignment aln = global("abc", "abc", 1, -1, -2, -2);
    assertAlignment(aln, 3, List.of(m(0, 0, 3)), 3, 0, 0, 0, 0);
  }

  private static Fragment m(int a, int b, int len) {
    return new Fragment(FragmentType.Match, a, b, len);
  }

  private static Alignment local(String a, String b, int m, int x, int go, int ge) {
    return SeqSmith.localAlign(enc(a), enc(b), matrix(m, x), go, ge);
  }

  private static Alignment global(String a, String b, int m, int x, int go, int ge) {
    return SeqSmith.globalAlign(enc(a), enc(b), matrix(m, x), go, ge);
  }

  private static Alignment localGlobal(String a, String b, int m, int x, int go, int ge) {
    return SeqSmith.localGlobalAlign(enc(a), enc(b), matrix(m, x), go, ge);
  }

  private static Alignment overlap(String a, String b, int m, int x, int go, int ge) {
    return SeqSmith.overlapAlign(enc(a), enc(b), matrix(m, x), go, ge);
  }

  private static byte[] enc(String s) {
    return SeqSmith.encode(s, ALPHABET);
  }

  private static int[][] matrix(int match, int mismatch) {
    return SeqSmith.makeScoreMatrix(ALPHABET, match, mismatch);
  }

  private static void assertAlignment(
      Alignment aln, int score, List<Fragment> frags, int exact, int pos, int neg, int aGap, int bGap) {
    assertEquals(score, aln.score(), "score");
    assertEquals(frags, aln.fragments(), "fragments");
    assertEquals(new AlignmentStats(exact, pos, neg, aGap, bGap), aln.stats(), "stats");
  }
}
