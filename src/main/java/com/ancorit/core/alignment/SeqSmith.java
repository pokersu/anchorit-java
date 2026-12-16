package com.ancorit.core.alignment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * Pure-Java port of seq-smith's alignment core: four alignment strategies
 * (local / global / local-global / overlap), all using affine gaps (Gotoh),
 * plus {@code encode}/{@code decode}/{@code makeScoreMatrix} and the CIGAR /
 * ASCII formatting helpers.
 *
 * <p>Sequence A is the reference, sequence B is the query. Offsets inside
 * {@link Fragment} follow seq-smith: {@code sa_start} indexes A, {@code sb_start}
 * indexes B. {@link FragmentType#AGap} is a gap in A (consumes B only);
 * {@link FragmentType#BGap} is a gap in B (consumes A only).
 */
public final class SeqSmith {

  private SeqSmith() {}

  // 2-bit 回溯方向：每个 DP cell 只存 4 态方向（而非原 gap 长度编码的 int）。
  private static final int DIR_MATCH = 0; // 对角线匹配
  private static final int DIR_GAP_A = 1; // 竖 gap：消耗 B（query），回溯向上
  private static final int DIR_GAP_B = 2; // 横 gap：消耗 A（reference），回溯向左
  private static final int DIR_STOP = 3; // 局部对齐停止

  /** 2-bit 方向矩阵：每字节存 4 个 cell，空间是原 int[][] 的 1/16。 */
  private static final class DirMatrix {
    private final byte[] data;
    private final int m;

    DirMatrix(int n, int m) {
      this.data = new byte[(n * m + 3) / 4];
      this.m = m;
    }

    void set(int col, int row, int dir) {
      int idx = col * m + row;
      int shift = (idx & 3) * 2;
      data[idx >> 2] = (byte) ((data[idx >> 2] & ~(3 << shift)) | (dir << shift));
    }

    int get(int col, int row) {
      int idx = col * m + row;
      return (data[idx >> 2] >> ((idx & 3) * 2)) & 3;
    }
  }

  private enum Mode {
    LOCAL,
    GLOBAL,
    LOCAL_GLOBAL,
    OVERLAP
  }

  // ---------------------------------------------------------------------
  // encode / decode / score matrix
  // ---------------------------------------------------------------------

  public static byte[] encode(String seq, String alphabet) {
    byte[] out = new byte[seq.length()];
    for (int i = 0; i < seq.length(); i++) {
      int idx = alphabet.indexOf(seq.charAt(i));
      if (idx < 0) {
        throw new IllegalArgumentException("character '" + seq.charAt(i) + "' not in alphabet");
      }
      out[i] = (byte) idx;
    }
    return out;
  }

  /** Mirrors Rust {@code encode_chars}: encode Unicode code points over {@code alphabet}. */
  public static byte[] encodeChars(int[] chars, String alphabet) {
    byte[] out = new byte[chars.length];
    for (int i = 0; i < chars.length; i++) {
      int cp = chars[i];
      int idx = cp <= 0xFFFF ? alphabet.indexOf((char) cp) : -1;
      if (idx < 0) {
        throw new IllegalArgumentException(
            "code point U+" + Integer.toHexString(cp) + " not in alphabet");
      }
      out[i] = (byte) idx;
    }
    return out;
  }

  public static String decode(byte[] seq, String alphabet) {
    StringBuilder sb = new StringBuilder(seq.length);
    for (byte b : seq) {
      sb.append(alphabet.charAt(b & 0xFF));
    }
    return sb.toString();
  }

  public static int[][] makeScoreMatrix(String alphabet, int match, int mismatch) {
    return makeScoreMatrix(alphabet, match, mismatch, "", null);
  }

  public static int[][] makeScoreMatrix(
      String alphabet, int match, int mismatch, String ambiguous, Integer ambiguousMatchScore) {
    int n = alphabet.length();
    int[][] m = new int[n][n];
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        m[i][j] = mismatch;
      }
      m[i][i] = match;
    }
    if (ambiguous != null && !ambiguous.isEmpty()) {
      if (ambiguousMatchScore == null) {
        throw new IllegalArgumentException(
            "ambiguous_match_score and ambiguous must both be provided");
      }
      for (char c : ambiguous.toCharArray()) {
        if (alphabet.indexOf(c) < 0) {
          throw new IllegalArgumentException("all ambiguous characters must be in the alphabet");
        }
      }
      for (int i = 0; i < n; i++) {
        if (ambiguous.indexOf(alphabet.charAt(i)) >= 0) {
          for (int j = 0; j < n; j++) {
            m[i][j] = ambiguousMatchScore;
            m[j][i] = ambiguousMatchScore;
          }
        }
      }
    }
    return m;
  }

  // ---------------------------------------------------------------------
  // align entry points
  // ---------------------------------------------------------------------

  public static Alignment localAlign(byte[] a, byte[] b, int[][] matrix, int gapOpen, int gapExtend) {
    return align(a, b, matrix, gapOpen, gapExtend, Mode.LOCAL);
  }

  public static Alignment globalAlign(byte[] a, byte[] b, int[][] matrix, int gapOpen, int gapExtend) {
    return align(a, b, matrix, gapOpen, gapExtend, Mode.GLOBAL);
  }

  public static Alignment localGlobalAlign(byte[] a, byte[] b, int[][] matrix, int gapOpen, int gapExtend) {
    return align(a, b, matrix, gapOpen, gapExtend, Mode.LOCAL_GLOBAL);
  }

  public static Alignment overlapAlign(byte[] a, byte[] b, int[][] matrix, int gapOpen, int gapExtend) {
    return align(a, b, matrix, gapOpen, gapExtend, Mode.OVERLAP);
  }

  // ---------------------------------------------------------------------
  // 1-vs-many batch variants (seq-smith's `*_many`; numThreads is accepted
  // for signature parity and ignored — the JDK parallel stream pool is used)
  // ---------------------------------------------------------------------

  public static List<Alignment> localAlignMany(
      byte[] a, List<byte[]> bs, int[][] matrix, int gapOpen, int gapExtend, Integer numThreads) {
    return bs.parallelStream().map(b -> align(a, b, matrix, gapOpen, gapExtend, Mode.LOCAL)).toList();
  }

  public static List<Alignment> globalAlignMany(
      byte[] a, List<byte[]> bs, int[][] matrix, int gapOpen, int gapExtend, Integer numThreads) {
    return bs.parallelStream().map(b -> align(a, b, matrix, gapOpen, gapExtend, Mode.GLOBAL)).toList();
  }

  public static List<Alignment> localGlobalAlignMany(
      byte[] a, List<byte[]> bs, int[][] matrix, int gapOpen, int gapExtend, Integer numThreads) {
    return bs.parallelStream()
        .map(b -> align(a, b, matrix, gapOpen, gapExtend, Mode.LOCAL_GLOBAL))
        .toList();
  }

  public static List<Alignment> overlapAlignMany(
      byte[] a, List<byte[]> bs, int[][] matrix, int gapOpen, int gapExtend, Integer numThreads) {
    return bs.parallelStream().map(b -> align(a, b, matrix, gapOpen, gapExtend, Mode.OVERLAP)).toList();
  }

  // ---------------------------------------------------------------------
  // Gotoh affine-gap core
  // ---------------------------------------------------------------------

  private static void validate(byte[] sa, byte[] sb, int[][] matrix, int gapOpen, int gapExtend) {
    if (sa.length == 0 || sb.length == 0) {
      throw new IllegalArgumentException("Input sequences cannot be empty.");
    }
    if (gapOpen >= 0 || gapExtend >= 0) {
      throw new IllegalArgumentException("Gap penalties must be negative.");
    }
    if (matrix.length == 0 || matrix.length != matrix[0].length) {
      throw new IllegalArgumentException("Score matrix must be square.");
    }
  }

  private static int gapCost(int len, int gapOpen, int gapExtend) {
    return len == 0 ? 0 : gapOpen + gapExtend * (len - 1);
  }

  private static int matchScore(byte[] sa, byte[] sb, int[][] matrix, int row, int col) {
    return matrix[sa[col] & 0xFF][sb[row] & 0xFF];
  }

  private static Alignment align(
      byte[] sa, byte[] sb, int[][] matrix, int gapOpen, int gapExtend, Mode mode) {
    validate(sa, sb, matrix, gapOpen, gapExtend);
    int n = sa.length;
    int m = sb.length;

    int[] prev = new int[m];
    int[] curr = new int[m];
    int[] hgapScore = new int[m];
    int[] hgapPos = new int[m];
    DirMatrix dir = new DirMatrix(n, m);

    int maxScore = 0;
    int maxRow = 0;
    int maxCol = 0;

    boolean globalB = mode == Mode.GLOBAL || mode == Mode.LOCAL_GLOBAL;

    // Row initialization.
    for (int row = 0; row < m; row++) {
      hgapPos[row] = -1;
      if (globalB) {
        int s = gapCost(row + 1, gapOpen, gapExtend);
        prev[row] = s;
        hgapScore[row] = s + gapOpen;
      } else {
        prev[row] = 0;
        hgapScore[row] = gapOpen;
      }
    }

    int[] vgap = new int[2]; // [0] = vgap_score, [1] = vgap_pos

    for (int col = 0; col < n; col++) {
      vgap[1] = -1;
      if (mode == Mode.GLOBAL) {
        vgap[0] = gapCost(col + 1, gapOpen, gapExtend) + gapOpen;
      } else {
        vgap[0] = gapOpen;
      }

      int ms0 = matchScore(sa, sb, matrix, 0, col);
      if (mode == Mode.GLOBAL) {
        ms0 += gapCost(col, gapOpen, gapExtend);
      }
      boolean clip = mode == Mode.LOCAL;
      int[] c0 = computeCell(ms0, vgap[0], hgapScore, 0, clip);
      curr[0] = c0[0];
      dir.set(col, 0, c0[1]);
      if (mode == Mode.LOCAL && curr[0] >= maxScore) {
        maxScore = curr[0];
        maxRow = 0;
        maxCol = col;
      }
      updateGaps(0, col, curr[0], gapOpen, gapExtend, vgap, hgapScore, hgapPos);

      for (int row = 1; row < m; row++) {
        int ms = prev[row - 1] + matchScore(sa, sb, matrix, row, col);
        int[] res = computeCell(ms, vgap[0], hgapScore, row, clip);
        curr[row] = res[0];
        dir.set(col, row, res[1]);
        if (mode == Mode.LOCAL && curr[row] >= maxScore) {
          maxScore = curr[row];
          maxRow = row;
          maxCol = col;
        }
        updateGaps(row, col, curr[row], gapOpen, gapExtend, vgap, hgapScore, hgapPos);
      }

      if (mode == Mode.LOCAL_GLOBAL || mode == Mode.OVERLAP) {
        if (curr[m - 1] >= maxScore) {
          maxScore = curr[m - 1];
          maxRow = m - 1;
          maxCol = col;
        }
      }

      int[] tmp = prev;
      prev = curr;
      curr = tmp;
    }

    if (mode == Mode.GLOBAL) {
      maxScore = prev[m - 1];
      maxRow = m - 1;
      maxCol = n - 1;
    }

    if (mode == Mode.OVERLAP) {
      for (int row = 0; row < m; row++) {
        if (prev[row] >= maxScore) {
          maxScore = prev[row];
          maxRow = row;
          maxCol = n - 1;
        }
      }
    }

    List<Fragment> fragments = traceback(dir, maxCol, maxRow, mode == Mode.GLOBAL, globalB);
    AlignmentStats stats = computeStats(sa, sb, matrix, fragments);
    return new Alignment(maxScore, stats, fragments);
  }

  /**
   * Returns {@code [score, direction]} where direction is the 2-bit encoding:
   * {@link #DIR_MATCH}, {@link #DIR_GAP_A}, {@link #DIR_GAP_B}, or {@link #DIR_STOP}.
   */
  private static int[] computeCell(
      int score, int vgapScore, int[] hgapScore, int row, boolean clip) {
    int dir = DIR_MATCH;
    if (score < vgapScore) {
      score = vgapScore;
      dir = DIR_GAP_A;
    }
    if (score < hgapScore[row]) {
      score = hgapScore[row];
      dir = DIR_GAP_B;
    }
    if (clip && score < 0) {
      return new int[] {0, DIR_STOP};
    }
    return new int[] {score, dir};
  }

  private static void updateGaps(
      int row,
      int col,
      int score,
      int gapOpen,
      int gapExtend,
      int[] vgap,
      int[] hgapScore,
      int[] hgapPos) {
    if (score + gapOpen >= vgap[0] + gapExtend) {
      vgap[0] = score + gapOpen;
      vgap[1] = row;
    } else {
      vgap[0] = vgap[0] + gapExtend;
    }
    if (score + gapOpen >= hgapScore[row] + gapExtend) {
      hgapScore[row] = score + gapOpen;
      hgapPos[row] = col;
    } else {
      hgapScore[row] = hgapScore[row] + gapExtend;
    }
  }

  private static List<Fragment> traceback(
      DirMatrix dir, int startCol, int startRow, boolean globalA, boolean globalB) {
    List<Fragment> result = new ArrayList<>();
    int sCol = startCol;
    int sRow = startRow;
    int dKind = DIR_MATCH;

    while (sCol >= 0 && sRow >= 0) {
      int d = dir.get(sCol, sRow);
      dKind = d;

      if (d == DIR_STOP) {
        break;
      }
      if (d == DIR_GAP_A) {
        // 竖 gap：消耗 B（query），向上逐格走并合并连续同方向格。
        int len = 0;
        while (sRow >= 0 && dir.get(sCol, sRow) == DIR_GAP_A) {
          sRow--;
          len++;
        }
        result.add(new Fragment(FragmentType.AGap, sCol + 1, sRow + 1, len));
      } else if (d == DIR_GAP_B) {
        // 横 gap：消耗 A（reference），向左逐格走并合并连续同方向格。
        int len = 0;
        while (sCol >= 0 && dir.get(sCol, sRow) == DIR_GAP_B) {
          sCol--;
          len++;
        }
        result.add(new Fragment(FragmentType.BGap, sCol + 1, sRow + 1, len));
      } else {
        // 对角线匹配：对角逐格走并合并连续 Match。
        int count = 0;
        while (true) {
          sCol--;
          sRow--;
          count++;
          if (sCol < 0 || sRow < 0) {
            break;
          }
          if (dir.get(sCol, sRow) != DIR_MATCH) {
            break;
          }
        }
        result.add(new Fragment(FragmentType.Match, sCol + 1, sRow + 1, count));
      }
    }

    if (dKind != DIR_STOP) {
      if (globalB && sRow >= 0) {
        result.add(new Fragment(FragmentType.AGap, 0, 0, sRow + 1));
      }
      if (globalA && sCol >= 0) {
        result.add(new Fragment(FragmentType.BGap, 0, 0, sCol + 1));
      }
    }

    Collections.reverse(result);
    return result;
  }

  private static AlignmentStats computeStats(
      byte[] sa, byte[] sb, int[][] matrix, List<Fragment> fragments) {
    int exact = 0, pos = 0, neg = 0, aGaps = 0, bGaps = 0;
    for (Fragment f : fragments) {
      switch (f.type()) {
        case Match -> {
          for (int k = 0; k < f.len(); k++) {
            byte ca = sa[f.aStart() + k];
            byte cb = sb[f.bStart() + k];
            if (ca == cb) {
              exact++;
            } else if (matrix[ca & 0xFF][cb & 0xFF] > 0) {
              pos++;
            } else {
              neg++;
            }
          }
        }
        case AGap -> aGaps += f.len();
        case BGap -> bGaps += f.len();
      }
    }
    return new AlignmentStats(exact, pos, neg, aGaps, bGaps);
  }

  // ---------------------------------------------------------------------
  // CIGAR / ASCII formatting
  // ---------------------------------------------------------------------

  public static String generateCigar(Alignment alignment) {
    StringBuilder sb = new StringBuilder();
    for (Fragment f : alignment.fragments()) {
      char op = switch (f.type()) {
        case Match -> 'M';
        case AGap -> 'I';
        case BGap -> 'D';
      };
      sb.append(f.len()).append(op);
    }
    return sb.toString();
  }

  public static String[] formatAlignmentAscii(
      byte[] a, byte[] b, List<Fragment> fragments, String alphabet) {
    String sa = decode(a, alphabet);
    String sb = decode(b, alphabet);
    StringBuilder alignedA = new StringBuilder();
    StringBuilder alignedB = new StringBuilder();
    for (Fragment f : fragments) {
      switch (f.type()) {
        case Match -> {
          alignedA.append(sa, f.aStart(), f.aStart() + f.len());
          alignedB.append(sb, f.bStart(), f.bStart() + f.len());
        }
        case AGap -> {
          alignedA.append("-".repeat(f.len()));
          alignedB.append(sb, f.bStart(), f.bStart() + f.len());
        }
        case BGap -> {
          alignedA.append(sa, f.aStart(), f.aStart() + f.len());
          alignedB.append("-".repeat(f.len()));
        }
      }
    }
    return new String[] {alignedA.toString(), alignedB.toString()};
  }

  // ---------------------------------------------------------------------
  // top-k ungapped local align (seq-smith's top_k_ungapped_local_align)
  // ---------------------------------------------------------------------

  private record Candidate(int score, int saStart, int sbStart, int len) {}

  private static final java.util.Comparator<Candidate> CANDIDATE_CMP =
      (a, b) -> {
        if (a.score != b.score) {
          return Integer.compare(b.score, a.score);
        }
        if (a.saStart != b.saStart) {
          return Integer.compare(b.saStart, a.saStart);
        }
        return Integer.compare(b.sbStart, a.sbStart);
      };

  private static void pushCandidate(
      java.util.PriorityQueue<Candidate> candidates, int score, int saStart, int sbStart, int len) {
    if (score > 0) {
      candidates.add(new Candidate(score, saStart, sbStart, len));
    }
  }

  private static void processDiagonal(
      byte[] sa,
      byte[] sb,
      int[][] matrix,
      int startRow,
      int startCol,
      int maxLen,
      java.util.PriorityQueue<Candidate> candidates) {
    int currScore = 0;
    int segmentStart = 0;
    int peakScore = 0;
    int peakIdx = 0;
    for (int i = 0; i < maxLen; i++) {
      int val = matrix[sa[startCol + i] & 0xFF][sb[startRow + i] & 0xFF];
      if (currScore == 0 && val <= 0) {
        continue;
      }
      if (currScore == 0) {
        segmentStart = i;
      }
      currScore += val;
      if (currScore <= 0) {
        pushCandidate(
            candidates,
            peakScore,
            startCol + segmentStart,
            startRow + segmentStart,
            peakIdx - segmentStart + 1);
        currScore = 0;
        peakScore = 0;
      } else if (currScore > peakScore) {
        peakScore = currScore;
        peakIdx = i;
      }
    }
    pushCandidate(
        candidates,
        peakScore,
        startCol + segmentStart,
        startRow + segmentStart,
        peakIdx - segmentStart + 1);
  }

  private static int backwardToKadaneReset(
      byte[] sa,
      byte[] sb,
      int[][] matrix,
      int originRow,
      int originCol,
      int spanStart,
      int xDrop) {
    int backSum = 0;
    int backMax = 0;
    int newStart = spanStart;
    int p = spanStart;
    while (p > 0) {
      p--;
      int val = matrix[sa[originCol + p] & 0xFF][sb[originRow + p] & 0xFF];
      backSum += val;
      if (backSum > backMax) {
        backMax = backSum;
        newStart = p;
      }
      if (backSum < backMax - xDrop) {
        break;
      }
    }
    return newStart;
  }

  private static int processSpan(
      byte[] sa,
      byte[] sb,
      int[][] matrix,
      java.util.PriorityQueue<Candidate> candidates,
      int originRow,
      int originCol,
      int maxLen,
      int spanStart,
      int spanEnd,
      int xDrop) {
    int newStart = backwardToKadaneReset(sa, sb, matrix, originRow, originCol, spanStart, xDrop);
    int currScore = 0;
    int segmentStart = newStart;
    int peakScore = 0;
    int peakIdx = newStart;
    for (int i = newStart; i < maxLen; i++) {
      int val = matrix[sa[originCol + i] & 0xFF][sb[originRow + i] & 0xFF];
      if (currScore == 0 && val <= 0) {
        continue;
      }
      if (currScore == 0) {
        segmentStart = i;
      }
      currScore += val;
      if (currScore <= 0) {
        pushCandidate(
            candidates,
            peakScore,
            originCol + segmentStart,
            originRow + segmentStart,
            peakIdx - segmentStart + 1);
        currScore = 0;
        peakScore = 0;
        if (i >= spanEnd) {
          return i + 1;
        }
      } else if (currScore > peakScore) {
        peakScore = currScore;
        peakIdx = i;
      }
    }
    if (peakScore > 0) {
      pushCandidate(
          candidates,
          peakScore,
          originCol + segmentStart,
          originRow + segmentStart,
          peakIdx - segmentStart + 1);
    }
    return maxLen;
  }

  private static List<Alignment> selectTopK(
      byte[] sa,
      byte[] sb,
      int[][] matrix,
      java.util.PriorityQueue<Candidate> candidates,
      int k,
      boolean filterOverlapA,
      boolean filterOverlapB) {
    List<Alignment> result = new ArrayList<>();
    while (result.size() < k) {
      Candidate c = candidates.poll();
      if (c == null) {
        break;
      }
      int saEnd = c.saStart + c.len;
      int sbEnd = c.sbStart + c.len;
      boolean overlap = false;
      for (Alignment prev : result) {
        Fragment f = prev.fragments().get(0);
        int pSaEnd = f.aStart() + f.len();
        int pSbEnd = f.bStart() + f.len();
        boolean overlapsA = filterOverlapA && c.saStart < pSaEnd && saEnd > f.aStart();
        boolean overlapsB = filterOverlapB && c.sbStart < pSbEnd && sbEnd > f.bStart();
        if (overlapsA || overlapsB) {
          overlap = true;
          break;
        }
      }
      if (!overlap) {
        int exact = 0;
        int pos = 0;
        int neg = 0;
        for (int i = 0; i < c.len; i++) {
          int col = c.saStart + i;
          int row = c.sbStart + i;
          if (sa[col] == sb[row]) {
            exact++;
          } else if (matrix[sa[col] & 0xFF][sb[row] & 0xFF] > 0) {
            pos++;
          } else {
            neg++;
          }
        }
        result.add(
            new Alignment(
                c.score,
                new AlignmentStats(exact, pos, neg, 0, 0),
                List.of(new Fragment(FragmentType.Match, c.saStart, c.sbStart, c.len))));
      }
    }
    return result;
  }

  public static List<Alignment> topKUngappedLocalAlign(
      byte[] sa, byte[] sb, int[][] matrix, int k, boolean filterOverlapA, boolean filterOverlapB) {
    if (sa.length == 0 || sb.length == 0) {
      throw new IllegalArgumentException("Input sequences cannot be empty.");
    }
    if (matrix.length == 0 || matrix.length != matrix[0].length) {
      throw new IllegalArgumentException("Score matrix must be square.");
    }
    int saLen = sa.length;
    int sbLen = sb.length;
    java.util.PriorityQueue<Candidate> candidates = new java.util.PriorityQueue<>(CANDIDATE_CMP);
    for (int startCol = 0; startCol < saLen; startCol++) {
      int maxLen = Math.min(saLen - startCol, sbLen);
      processDiagonal(sa, sb, matrix, 0, startCol, maxLen, candidates);
    }
    for (int startRow = 1; startRow < sbLen; startRow++) {
      int maxLen = Math.min(saLen, sbLen - startRow);
      processDiagonal(sa, sb, matrix, startRow, 0, maxLen, candidates);
    }
    return selectTopK(sa, sb, matrix, candidates, k, filterOverlapA, filterOverlapB);
  }

  public static List<List<Alignment>> topKUngappedLocalAlignMany(
      byte[] sa,
      List<byte[]> sbs,
      int[][] matrix,
      int k,
      Integer numThreads,
      boolean filterOverlapA,
      boolean filterOverlapB) {
    return sbs.parallelStream()
        .map(b -> topKUngappedLocalAlign(sa, b, matrix, k, filterOverlapA, filterOverlapB))
        .toList();
  }

  public static List<Alignment> topKUngappedLocalAlignKmer(
      byte[] sa,
      byte[] sb,
      int[][] matrix,
      int k,
      int kmerSize,
      int maxHitsPerKmer,
      int maxHitGap,
      int minKmerHitsPerSpan,
      boolean filterOverlapA,
      boolean filterOverlapB) {
    if (kmerSize == 0 || kmerSize > 8) {
      throw new IllegalArgumentException("kmer_size must be in [1, 8]");
    }
    if (minKmerHitsPerSpan == 0) {
      return topKUngappedLocalAlign(sa, sb, matrix, k, filterOverlapA, filterOverlapB);
    }
    int saLen = sa.length;
    int sbLen = sb.length;
    if (saLen < kmerSize || sbLen < kmerSize) {
      return List.of();
    }

    long kmerMask = kmerSize == 8 ? -1L : (1L << (8 * kmerSize)) - 1;

    java.util.HashMap<Long, java.util.List<Integer>> kmerIndex = new java.util.HashMap<>();
    long rolling = 0;
    for (int i = 0; i < saLen; i++) {
      rolling = ((rolling << 8) | (sa[i] & 0xFFL)) & kmerMask;
      if (i + 1 >= kmerSize) {
        int pos = i + 1 - kmerSize;
        kmerIndex.computeIfAbsent(rolling, x -> new ArrayList<>()).add(pos);
      }
    }

    int numDiagonals = saLen + sbLen - 1;
    int diagOffset = sbLen - 1;
    int[] openCount = new int[numDiagonals];
    int[] openStart = new int[numDiagonals];
    int[] openLast = new int[numDiagonals];
    java.util.List<int[]> closedSpans = new ArrayList<>(); // {diagIdx, startPos, endPos, count}

    rolling = 0;
    for (int i = 0; i < sbLen; i++) {
      rolling = ((rolling << 8) | (sb[i] & 0xFFL)) & kmerMask;
      if (i + 1 >= kmerSize) {
        int sbPos = i + 1 - kmerSize;
        java.util.List<Integer> positions = kmerIndex.get(rolling);
        if (positions != null && positions.size() <= maxHitsPerKmer) {
          for (int saPos : positions) {
            int diagIdx = saPos - sbPos + diagOffset;
            int pos = Math.min(saPos, sbPos);
            if (openCount[diagIdx] == 0) {
              openCount[diagIdx] = 1;
              openStart[diagIdx] = pos;
              openLast[diagIdx] = pos;
            } else if (pos - openLast[diagIdx] > maxHitGap) {
              closedSpans.add(new int[] {diagIdx, openStart[diagIdx], openLast[diagIdx], openCount[diagIdx]});
              openCount[diagIdx] = 1;
              openStart[diagIdx] = pos;
              openLast[diagIdx] = pos;
            } else {
              openCount[diagIdx]++;
              openLast[diagIdx] = pos;
            }
          }
        }
      }
    }
    for (int d = 0; d < numDiagonals; d++) {
      if (openCount[d] > 0) {
        closedSpans.add(new int[] {d, openStart[d], openLast[d], openCount[d]});
      }
    }

    closedSpans.sort((x, y) -> x[0] != y[0] ? Integer.compare(x[0], y[0]) : Integer.compare(x[1], y[1]));

    java.util.PriorityQueue<Candidate> candidates = new java.util.PriorityQueue<>(CANDIDATE_CMP);
    int currentDiag = Integer.MAX_VALUE;
    int resumePos = 0;
    for (int[] span : closedSpans) {
      if (span[3] < minKmerHitsPerSpan) {
        continue;
      }
      if (span[0] != currentDiag) {
        currentDiag = span[0];
        resumePos = 0;
      }
      int spanStart = span[1];
      int spanEnd = span[2];
      if (spanStart < resumePos) {
        continue;
      }
      int diag = span[0] - diagOffset;
      int originRow = diag >= 0 ? 0 : -diag;
      int originCol = diag >= 0 ? diag : 0;
      int maxLen = Math.min(saLen - originCol, sbLen - originRow);
      resumePos = processSpan(
          sa, sb, matrix, candidates, originRow, originCol, maxLen, spanStart, spanEnd, maxHitGap);
    }
    return selectTopK(sa, sb, matrix, candidates, k, filterOverlapA, filterOverlapB);
  }

  // ---------------------------------------------------------------------
  // Unicode (non-ASCII) rule scoring — 方案 A: identical = +1, distinct = -1
  // ---------------------------------------------------------------------

  private static final int MASK_CP = Integer.MAX_VALUE;

  private static int unicodeMatch(int a, int b) {
    return a == b ? 1 : -1;
  }

  private static int unicodeMaskedMatch(int a, int b) {
    if (a == MASK_CP || b == MASK_CP) {
      return -100;
    }
    return a == b ? 1 : -1;
  }

  private static void validateInt(int[] sa, int[] sb, int gapOpen, int gapExtend) {
    if (sa.length == 0 || sb.length == 0) {
      throw new IllegalArgumentException("Input sequences cannot be empty.");
    }
    if (gapOpen >= 0 || gapExtend >= 0) {
      throw new IllegalArgumentException("Gap penalties must be negative.");
    }
  }

  private static Alignment alignInt(
      int[] sa, int[] sb, IntBinaryOperator matchScore, int gapOpen, int gapExtend, Mode mode) {
    validateInt(sa, sb, gapOpen, gapExtend);
    int n = sa.length;
    int m = sb.length;

    int[] prev = new int[m];
    int[] curr = new int[m];
    int[] hgapScore = new int[m];
    int[] hgapPos = new int[m];
    DirMatrix dir = new DirMatrix(n, m);

    int maxScore = 0;
    int maxRow = 0;
    int maxCol = 0;

    boolean globalB = mode == Mode.GLOBAL || mode == Mode.LOCAL_GLOBAL;

    for (int row = 0; row < m; row++) {
      hgapPos[row] = -1;
      if (globalB) {
        int s = gapCost(row + 1, gapOpen, gapExtend);
        prev[row] = s;
        hgapScore[row] = s + gapOpen;
      } else {
        prev[row] = 0;
        hgapScore[row] = gapOpen;
      }
    }

    int[] vgap = new int[2];

    for (int col = 0; col < n; col++) {
      vgap[1] = -1;
      if (mode == Mode.GLOBAL) {
        vgap[0] = gapCost(col + 1, gapOpen, gapExtend) + gapOpen;
      } else {
        vgap[0] = gapOpen;
      }

      int ms0 = matchScore.applyAsInt(sa[col], sb[0]);
      if (mode == Mode.GLOBAL) {
        ms0 += gapCost(col, gapOpen, gapExtend);
      }
      boolean clip = mode == Mode.LOCAL;
      int[] c0 = computeCell(ms0, vgap[0], hgapScore, 0, clip);
      curr[0] = c0[0];
      dir.set(col, 0, c0[1]);
      if (mode == Mode.LOCAL && curr[0] >= maxScore) {
        maxScore = curr[0];
        maxRow = 0;
        maxCol = col;
      }
      updateGaps(0, col, curr[0], gapOpen, gapExtend, vgap, hgapScore, hgapPos);

      for (int row = 1; row < m; row++) {
        int ms = prev[row - 1] + matchScore.applyAsInt(sa[col], sb[row]);
        int[] res = computeCell(ms, vgap[0], hgapScore, row, clip);
        curr[row] = res[0];
        dir.set(col, row, res[1]);
        if (mode == Mode.LOCAL && curr[row] >= maxScore) {
          maxScore = curr[row];
          maxRow = row;
          maxCol = col;
        }
        updateGaps(row, col, curr[row], gapOpen, gapExtend, vgap, hgapScore, hgapPos);
      }

      if (mode == Mode.LOCAL_GLOBAL || mode == Mode.OVERLAP) {
        if (curr[m - 1] >= maxScore) {
          maxScore = curr[m - 1];
          maxRow = m - 1;
          maxCol = col;
        }
      }

      int[] tmp = prev;
      prev = curr;
      curr = tmp;
    }

    if (mode == Mode.GLOBAL) {
      maxScore = prev[m - 1];
      maxRow = m - 1;
      maxCol = n - 1;
    }

    if (mode == Mode.OVERLAP) {
      for (int row = 0; row < m; row++) {
        if (prev[row] >= maxScore) {
          maxScore = prev[row];
          maxRow = row;
          maxCol = n - 1;
        }
      }
    }

    List<Fragment> fragments = traceback(dir, maxCol, maxRow, mode == Mode.GLOBAL, globalB);
    AlignmentStats stats = computeStatsInt(sa, sb, matchScore, fragments);
    return new Alignment(maxScore, stats, fragments);
  }

  private static AlignmentStats computeStatsInt(
      int[] sa, int[] sb, IntBinaryOperator matchScore, List<Fragment> fragments) {
    int exact = 0, pos = 0, neg = 0, aGaps = 0, bGaps = 0;
    for (Fragment f : fragments) {
      switch (f.type()) {
        case Match -> {
          for (int k = 0; k < f.len(); k++) {
            int ca = sa[f.aStart() + k];
            int cb = sb[f.bStart() + k];
            if (ca == cb) {
              exact++;
            } else if (matchScore.applyAsInt(ca, cb) > 0) {
              pos++;
            } else {
              neg++;
            }
          }
        }
        case AGap -> aGaps += f.len();
        case BGap -> bGaps += f.len();
      }
    }
    return new AlignmentStats(exact, pos, neg, aGaps, bGaps);
  }

  public static Alignment localAlignUnicode(int[] a, int[] b, int gapOpen, int gapExtend) {
    return alignInt(a, b, SeqSmith::unicodeMatch, gapOpen, gapExtend, Mode.LOCAL);
  }

  public static Alignment globalAlignUnicode(int[] a, int[] b, int gapOpen, int gapExtend) {
    return alignInt(a, b, SeqSmith::unicodeMatch, gapOpen, gapExtend, Mode.GLOBAL);
  }

  public static Alignment localGlobalAlignUnicode(int[] a, int[] b, int gapOpen, int gapExtend) {
    return alignInt(a, b, SeqSmith::unicodeMatch, gapOpen, gapExtend, Mode.LOCAL_GLOBAL);
  }

  public static Alignment overlapAlignUnicode(int[] a, int[] b, int gapOpen, int gapExtend) {
    return alignInt(a, b, SeqSmith::unicodeMatch, gapOpen, gapExtend, Mode.OVERLAP);
  }

  public static Alignment localAlignUnicodeMasked(int[] a, int[] b, int gapOpen, int gapExtend) {
    return alignInt(a, b, SeqSmith::unicodeMaskedMatch, gapOpen, gapExtend, Mode.LOCAL);
  }

  public static List<Alignment> localGlobalAlignManyUnicode(
      int[] a, List<int[]> bs, int gapOpen, int gapExtend) {
    List<Alignment> out = new ArrayList<>();
    for (int[] b : bs) {
      out.add(localGlobalAlignUnicode(a, b, gapOpen, gapExtend));
    }
    return out;
  }

  private static void processDiagonalInt(
      int[] sa,
      int[] sb,
      IntBinaryOperator matchScore,
      int startRow,
      int startCol,
      int maxLen,
      java.util.PriorityQueue<Candidate> candidates) {
    int currScore = 0;
    int segmentStart = 0;
    int peakScore = 0;
    int peakIdx = 0;
    for (int i = 0; i < maxLen; i++) {
      int val = matchScore.applyAsInt(sa[startCol + i], sb[startRow + i]);
      if (currScore == 0 && val <= 0) {
        continue;
      }
      if (currScore == 0) {
        segmentStart = i;
      }
      currScore += val;
      if (currScore <= 0) {
        pushCandidate(
            candidates,
            peakScore,
            startCol + segmentStart,
            startRow + segmentStart,
            peakIdx - segmentStart + 1);
        currScore = 0;
        peakScore = 0;
      } else if (currScore > peakScore) {
        peakScore = currScore;
        peakIdx = i;
      }
    }
    pushCandidate(
        candidates,
        peakScore,
        startCol + segmentStart,
        startRow + segmentStart,
        peakIdx - segmentStart + 1);
  }

  private static List<Alignment> selectTopKInt(
      int[] sa,
      int[] sb,
      IntBinaryOperator matchScore,
      java.util.PriorityQueue<Candidate> candidates,
      int k,
      boolean filterOverlapA,
      boolean filterOverlapB) {
    List<Alignment> result = new ArrayList<>();
    while (result.size() < k) {
      Candidate c = candidates.poll();
      if (c == null) {
        break;
      }
      int saEnd = c.saStart + c.len;
      int sbEnd = c.sbStart + c.len;
      boolean overlap = false;
      for (Alignment prev : result) {
        Fragment f = prev.fragments().get(0);
        int pSaEnd = f.aStart() + f.len();
        int pSbEnd = f.bStart() + f.len();
        boolean overlapsA = filterOverlapA && c.saStart < pSaEnd && saEnd > f.aStart();
        boolean overlapsB = filterOverlapB && c.sbStart < pSbEnd && sbEnd > f.bStart();
        if (overlapsA || overlapsB) {
          overlap = true;
          break;
        }
      }
      if (!overlap) {
        int exact = 0;
        int pos = 0;
        int neg = 0;
        for (int i = 0; i < c.len; i++) {
          int col = c.saStart + i;
          int row = c.sbStart + i;
          if (sa[col] == sb[row]) {
            exact++;
          } else if (matchScore.applyAsInt(sa[col], sb[row]) > 0) {
            pos++;
          } else {
            neg++;
          }
        }
        result.add(
            new Alignment(
                c.score,
                new AlignmentStats(exact, pos, neg, 0, 0),
                List.of(new Fragment(FragmentType.Match, c.saStart, c.sbStart, c.len))));
      }
    }
    return result;
  }

  public static List<Alignment> topKUngappedLocalAlignUnicode(
      int[] sa, int[] sb, int k, boolean filterOverlapA, boolean filterOverlapB) {
    if (sa.length == 0 || sb.length == 0) {
      throw new IllegalArgumentException("Input sequences cannot be empty.");
    }
    int saLen = sa.length;
    int sbLen = sb.length;
    java.util.PriorityQueue<Candidate> candidates = new java.util.PriorityQueue<>(CANDIDATE_CMP);
    for (int startCol = 0; startCol < saLen; startCol++) {
      int maxLen = Math.min(saLen - startCol, sbLen);
      processDiagonalInt(sa, sb, SeqSmith::unicodeMatch, 0, startCol, maxLen, candidates);
    }
    for (int startRow = 1; startRow < sbLen; startRow++) {
      int maxLen = Math.min(saLen, sbLen - startRow);
      processDiagonalInt(sa, sb, SeqSmith::unicodeMatch, startRow, 0, maxLen, candidates);
    }
    return selectTopKInt(sa, sb, SeqSmith::unicodeMatch, candidates, k, filterOverlapA, filterOverlapB);
  }

  public static List<List<Alignment>> topKUngappedLocalAlignManyUnicode(
      int[] sa, List<int[]> sbs, int k, boolean filterOverlapA, boolean filterOverlapB) {
    List<List<Alignment>> out = new ArrayList<>();
    for (int[] b : sbs) {
      out.add(topKUngappedLocalAlignUnicode(sa, b, k, filterOverlapA, filterOverlapB));
    }
    return out;
  }
}
