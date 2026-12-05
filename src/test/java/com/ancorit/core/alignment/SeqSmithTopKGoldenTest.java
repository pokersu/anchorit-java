package com.ancorit.core.alignment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Golden tests for {@code top_k_ungapped_local_align}, cross-checked against seq-smith 0.6.0. */
class SeqSmithTopKGoldenTest {

  private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789 ";

  private static List<Alignment> topK(String a, String b, int k) {
    return SeqSmith.topKUngappedLocalAlign(enc(a), enc(b), matrix(), k, true, true);
  }

  private static List<Alignment> topK(String a, String b, int k, boolean fa, boolean fb) {
    return SeqSmith.topKUngappedLocalAlign(enc(a), enc(b), matrix(), k, fa, fb);
  }

  private static byte[] enc(String s) {
    return SeqSmith.encode(s, ALPHABET);
  }

  private static int[][] matrix() {
    return SeqSmith.makeScoreMatrix(ALPHABET, 1, -1);
  }

  @Test
  void singleHsp() {
    List<Alignment> alns = topK("xxhelloyy", "hello", 1);
    assertEquals(1, alns.size());
    assertAlignment(alns.get(0), 5, new Fragment(FragmentType.Match, 2, 0, 5));
  }

  @Test
  void oneLongHspDespiteMismatch() {
    // "helloworld" vs "hellowarld": a single 10-char HSP with one mismatch
    List<Alignment> alns = topK("helloworld", "hellowarld", 2);
    assertEquals(1, alns.size());
    assertAlignment(alns.get(0), 8, new Fragment(FragmentType.Match, 0, 0, 10));
  }

  @Test
  void longMatchAcrossStrings() {
    List<Alignment> alns = topK("the quick brown fox", "a quick brown fox", 2);
    assertEquals(1, alns.size());
    assertAlignment(alns.get(0), 16, new Fragment(FragmentType.Match, 3, 1, 16));
  }

  @Test
  void picksBestOccurrence() {
    // "aaaa" occurs at 0..4 and 5..9; the best single HSP is the 5..9 one
    List<Alignment> alns = topK("aaaabaaaac", "aaaa", 3);
    assertEquals(1, alns.size());
    assertAlignment(alns.get(0), 4, new Fragment(FragmentType.Match, 5, 0, 4));
  }

  @Test
  void noOverlapFilterReturnsMore() {
    List<Alignment> alns = topK("aaaa", "aaaa", 3, false, false);
    assertEquals(3, alns.size());
    assertAlignment(alns.get(0), 4, new Fragment(FragmentType.Match, 0, 0, 4));
    assertAlignment(alns.get(1), 3, new Fragment(FragmentType.Match, 1, 0, 3));
    assertAlignment(alns.get(2), 3, new Fragment(FragmentType.Match, 0, 1, 3));
  }

  @Test
  void overlapFilterKeepsOnlyBest() {
    List<Alignment> alns = topK("aaaa", "aaaa", 3, true, true);
    assertEquals(1, alns.size());
    assertAlignment(alns.get(0), 4, new Fragment(FragmentType.Match, 0, 0, 4));
  }

  @Test
  void kmerVariantMatchesExhaustive() {
    List<Alignment> exhaustive = topK("the quick brown fox", "a quick brown fox", 2);
    List<Alignment> kmer =
        SeqSmith.topKUngappedLocalAlignKmer(
            enc("the quick brown fox"),
            enc("a quick brown fox"),
            matrix(),
            2,
            3,
            10,
            20,
            1,
            true,
            true);
    assertEquals(exhaustive, kmer);
  }

  private static void assertAlignment(Alignment aln, int score, Fragment fragment) {
    assertEquals(score, aln.score(), "score");
    assertEquals(List.of(fragment), aln.fragments(), "fragments");
  }
}
