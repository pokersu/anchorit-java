package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Layer-1 tests: strip_html / strip_spans / nfkd_alnum, cross-checked against anchorite. */
class TextNormalizerStripTest {

  @Test
  void nfkdAlnumDecomposes() {
    assertEquals("o", TextNormalizer.nfkdAlnum("ö".codePointAt(0)));
    assertEquals("fi", TextNormalizer.nfkdAlnum("ﬁ".codePointAt(0)));
    assertEquals("2", TextNormalizer.nfkdAlnum("²".codePointAt(0)));
  }

  @Test
  void stripSpansHtmlTags() {
    assertEquals(
        List.of(new Span(6, 11), new Span(12, 18)),
        TextNormalizer.stripSpans("Author<sup>1</sup>"));
  }

  @Test
  void stripSpansMarkdownLink() {
    assertEquals(
        List.of(new Span(0, 1), new Span(6, 22)),
        TextNormalizer.stripSpans("[hello](https://x.org)"));
  }

  @Test
  void stripSpansHtmlComment() {
    assertEquals(
        List.of(new Span(0, 11)), TextNormalizer.stripSpans("<!--page-->\nHello"));
  }

  @Test
  void strictStripHtmlSupTag() {
    assertEquals("author1", TextNormalizer.strict("Author<sup>1</sup>", true).text());
  }

  @Test
  void strictStripHtmlMarkdownLink() {
    assertEquals("hello", TextNormalizer.strict("[hello](https://x.org)", true).text());
    // without strip_html the URL contributes too (trailing space from ')')
    assertEquals("hello https x org ", TextNormalizer.strict("[hello](https://x.org)", false).text());
  }

  @Test
  void strictStripHtmlComment() {
    assertEquals("hello", TextNormalizer.strict("<!--page-->\nHello", true).text());
  }

  @Test
  void looseStripHtml() {
    assertEquals("hello", TextNormalizer.loose("[hello](https://x.org)", true).text());
  }
}
