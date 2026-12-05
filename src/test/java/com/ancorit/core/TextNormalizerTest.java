package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TextNormalizerTest {

  @Test
  void strictLowercasesAndCollapsesSpaces() {
    NormalizedText n = TextNormalizer.strict("Hello,  World!");
    // normalize_strict keeps the trailing space; trim() removes it
    assertEquals("hello world ", n.text());
    assertEquals("hello world", TextNormalizer.trim(n).text());
  }

  @Test
  void strictBuildsSourceMap() {
    NormalizedText n = TextNormalizer.strict("a, b");
    assertEquals("a b", n.text());
    // 'a'->0, ',' -> space at 1, ' ' collapsed, 'b'->3, sentinel=4
    assertArrayEquals(new int[] {0, 1, 3, 4}, n.sourceMap());
  }

  @Test
  void nfkdDecomposesAccentsAndLigatures() {
    assertEquals("topf", TextNormalizer.strict("Töpf").text());
    assertEquals("file", TextNormalizer.strict("ﬁle").text());
    assertEquals("2", TextNormalizer.strict("²").text());
  }

  @Test
  void combiningMarkIsZeroWidth() {
    // precomposed ö and decomposed o+combining-diaeresis normalize identically
    assertEquals("o", TextNormalizer.strict("ö").text());
    assertEquals("o", TextNormalizer.strict("o\u0308").text());
  }

  @Test
  void nonAsciiIsDropped() {
    // CJK has no ASCII alphanumeric base -> dropped entirely
    assertEquals("", TextNormalizer.strict("你好").text());
  }

  @Test
  void looseDropsSpaces() {
    assertEquals("casereport", TextNormalizer.loose("C A S E  R E P O R T").text());
  }
}
