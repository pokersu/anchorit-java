package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Edge cases for TextNormalizer: Unicode decomposition, whitespace, source-map accuracy. */
class TextNormalizerEdgeTest {

  @Test
  void emptyString() {
    assertEquals("", TextNormalizer.strict("").text());
    assertEquals("", TextNormalizer.loose("").text());
    assertEquals(0, TextNormalizer.strict("").len());
  }

  @Test
  void purePunctuationNormalizesToEmpty() {
    assertEquals("", TextNormalizer.strict(".,;:!?()[]{}\"'").text());
    assertEquals("", TextNormalizer.loose(".,;:!?").text());
  }

  @Test
  void digitsAreKept() {
    assertEquals("1234567890", TextNormalizer.strict("1234567890").text());
  }

  @Test
  void tabsAndNewlinesCollapseToSpace() {
    assertEquals("a b", TextNormalizer.strict("a\tb").text());
    assertEquals("a b", TextNormalizer.strict("a\nb").text());
    assertEquals("a b c", TextNormalizer.strict("a\t\n b  c").text());
  }

  @Test
  void ligaturesExpand() {
    assertEquals("fi", TextNormalizer.strict("ﬁ").text());
    assertEquals("ffi", TextNormalizer.strict("ﬃ").text());
    assertEquals("ff", TextNormalizer.strict("ﬀ").text());
    assertEquals("ffl", TextNormalizer.strict("ﬄ").text());
    assertEquals("st", TextNormalizer.strict("ﬆ").text());
  }

  @Test
  void superscriptsAndSubscriptsBecomeDigits() {
    assertEquals("2", TextNormalizer.strict("²").text());
    assertEquals("3", TextNormalizer.strict("³").text());
    assertEquals("2", TextNormalizer.strict("₂").text());
  }

  @Test
  void mathematicalAlphanumericsMapToAscii() {
    // Mathematical Italic Capital S -> S, etc.
    assertEquals("sensitivity", TextNormalizer.strict("𝑆𝑒𝑛𝑠𝑖𝑡𝑖𝑣𝑖𝑡𝑦").text());
  }

  @Test
  void precomposedAndDecomposedAreIdentical() {
    assertEquals(TextNormalizer.strict("ö").text(), TextNormalizer.strict("o\u0308").text());
    assertEquals(TextNormalizer.strict("café").text(), TextNormalizer.strict("cafe\u0301").text());
  }

  @Test
  void cjkKept() {
    assertEquals("你好世界", TextNormalizer.strict("你好世界").text());
    // mixed CJK + ascii: all letters are kept
    assertEquals("你a好b世", TextNormalizer.trim(TextNormalizer.strict("你a好b世")).text());
  }

  @Test
  void sourceMapIsAccurateForMultiByte() {
    // "aö b" — ö contributes 'o', the combining mark is zero-width
    NormalizedText n = TextNormalizer.strict("aö b");
    assertEquals("ao b", n.text());
    // each byte maps to a real source offset
    for (int i = 0; i < n.len(); i++) {
      long src = n.sourceStart(i);
      assertTrue(src >= 0 && src < "aö b".getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
    }
  }

  @Test
  void sourceMapSentinelIsSourceLength() {
    NormalizedText n = TextNormalizer.strict("hello world");
    assertEquals("hello world".getBytes(java.nio.charset.StandardCharsets.UTF_8).length, n.sourceEnd(n.len()));
  }

  @Test
  void looseDropsAllWhitespace() {
    assertEquals("abc", TextNormalizer.loose("a b  c").text());
    assertEquals("abc", TextNormalizer.loose("a\tb\nc").text());
  }

  @Test
  void nfkdAlnumMultiCharacter() {
    assertEquals("ffi", TextNormalizer.nfkdAlnum("ﬃ".codePointAt(0)));
    assertEquals("2", TextNormalizer.nfkdAlnum("²".codePointAt(0)));
    assertEquals("你", TextNormalizer.nfkdAlnum("你".codePointAt(0)));
  }

  @Test
  void trimRemovesLeadingAndTrailingSpaces() {
    NormalizedText n = TextNormalizer.trim(TextNormalizer.strict("  hello world  "));
    assertEquals("hello world", n.text());
  }
}
