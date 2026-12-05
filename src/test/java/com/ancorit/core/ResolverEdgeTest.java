package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Edge cases for Resolver / Stripper. */
class ResolverEdgeTest {

  @Test
  void emptyQuoteResolvesEmpty() {
    assertTrue(Resolver.resolveQuote("text", List.of(), "").isEmpty());
  }

  @Test
  void whitespaceOnlyQuoteResolvesEmpty() {
    assertTrue(Resolver.resolveQuote("text", List.of(), "   ").isEmpty());
  }

  @Test
  void isQuoteGroundedEmptyIsFalse() {
    assertFalse(Resolver.isQuoteGrounded("text", ""));
    assertFalse(Resolver.isQuoteGrounded("text", "   "));
  }

  @Test
  void locateEmptyQuoteIsNull() {
    assertNull(Resolver.locateQuoteSpan("text", ""));
  }

  @Test
  void quoteNormalizingToNothingIsUngrounded() {
    assertFalse(Resolver.isQuoteGrounded("text", "!!!"));
  }

  @Test
  void groundedQuoteWithEnoughLength() {
    String text = "The quick brown fox jumps over the lazy dog";
    assertTrue(Resolver.isQuoteGrounded(text, "quick brown fox jumps"));
  }

  @Test
  void locateReturnsSpan() {
    String text = "The quick brown fox jumps over the lazy dog";
    Span span = Resolver.locateQuoteSpan(text, "quick brown fox");
    assertTrue(span != null && span.start() >= 0 && span.end() <= text.length());
  }

  @Test
  void stripWithNoTagsIsIdentity() {
    StrippedMarkdown stripped = Stripper.strip("plain markdown, no tags");
    assertEquals("plain markdown, no tags", stripped.plainText());
    assertTrue(stripped.validationMap().isEmpty());
  }

  @Test
  void stripBalancedTags() {
    String annotated = "<span data-location=\"time:0,5\">hello</span> world";
    StrippedMarkdown stripped = Stripper.strip(annotated);
    assertEquals("hello world", stripped.plainText());
    assertEquals(1, stripped.validationMap().size());
    assertEquals(new TimeLocation(0, 5), stripped.validationMap().get(0).location());
  }
}
