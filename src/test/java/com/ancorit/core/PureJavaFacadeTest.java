package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.Ancorit;
import com.ancorit.core.alignment.Alignment;
import com.ancorit.core.alignment.SeqSmith;
import com.ancorit.nativeffi.NativeAncorit;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Public pure-Java surface: Locations codec, Ancorit JSON facade, explicit backend selection. */
class PureJavaFacadeTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void locationsParseRoundTripAllKinds() {
    List<Location> all =
        List.of(
            new TimeLocation(-5, 1500),
            new BBoxLocation(1, 2, 3, 4),
            new CellLocation("Sheet 1", 0, 1, 2, 3),
            new SelectorLocation("html:nth-of-type(1) > body:nth-of-type(1) > p:nth-of-type(1)"),
            new OffsetLocation(0, 13));
    for (Location loc : all) {
      Location parsed = Locations.parse(Locations.encode(loc));
      assertEquals(loc, parsed, "round-trip " + loc);
      assertEquals(loc.kind(), parsed.kind());
    }
    assertThrows(IllegalArgumentException.class, () -> Locations.parse("nocolon"));
    assertThrows(IllegalArgumentException.class, () -> Locations.parse("wat:1"));
    assertThrows(NumberFormatException.class, () -> Locations.parse("time:a,b"));
  }

  @Test
  void modelValueHelpersMatchRust() {
    assertEquals(3, new Span(2, 5).len());
    assertFalse(new Span(2, 5).isEmpty());
    assertTrue(new Span(5, 5).isEmpty());
    assertTrue(new Span(6, 5).isEmpty());
    assertTrue(new NormalizedText(new int[0], new long[] {0}, "abc").isEmpty());
    assertArrayEquals(
        new byte[] {0, 1, 2},
        SeqSmith.encodeChars(
            new int[] {'a', 'b', 'c'}, TextNormalizer.ALIGN_ALPHABET_STRICT));
  }

  @Test
  void seqAbstractionMatchesRustSequenceModule() {
    Seq ascii =
        Seq.fromChars("the quick brown fox".chars().toArray());
    Seq other =
        Seq.fromChars("a quick brown fox".chars().toArray());
    assertEquals(16, Seq.localAlign(ascii, other, false, -2, -2).score());
    assertEquals(15, Seq.localGlobalAlign(ascii, other, -2, -2).score());
    assertEquals(
        Seq.localAlign(ascii, other, false, -2, -2).score(),
        Seq.topKUngapped(ascii, other, 1).get(0).score());

    // Non-ASCII switches to the Unicode code-point path with rule scoring.
    int[] cps = "你好世界".codePoints().toArray();
    Seq uni = Seq.fromCps(cps);
    Alignment u = Seq.localAlign(uni, Seq.fromChars(cps), false, -2, -2);
    assertEquals(4, u.score());

    // Masking: masked positions score -100, so the local alignment starts after them.
    Seq masked = Seq.fromChars("hello".chars().toArray());
    masked.maskRange(0, 2);
    assertEquals(3, Seq.localAlign(masked, Seq.fromChars("hello".chars().toArray()), true, -2, -2).score());
    assertFalse(masked.allMasked());
    masked.maskRange(2, 3);
    assertTrue(masked.allMasked());
    Seq spaced = Seq.fromChars(" a".chars().toArray());
    assertTrue(spaced.isSpace(0));
    assertFalse(spaced.isSpace(1));
  }

  @Test
  void ancoritJsonFacadeMatchesLocatorAndAnnotate() throws Exception {
    String unitsJson =
        "[{\"text\":\"hello world\",\"kind\":\"time\",\"start_ms\":0,\"end_ms\":1500,\"source_index\":0},"
            + "{\"text\":\"goodbye\",\"kind\":\"time\",\"start_ms\":1500,\"end_ms\":2500,\"source_index\":1}]";
    String markdown = "Hello world. Goodbye.";
    assertEquals(
        Ancorit.annotate(markdown, Locator.parseUnits(unitsJson)),
        Ancorit.annotateFromJson(markdown, unitsJson));
    assertEquals(
        Locator.locate(unitsJson, "Hello world", "world", true, 0.5),
        Ancorit.locate(unitsJson, "Hello world", "world", true, 0.5));
    assertEquals(
        Locator.locate(unitsJson, "Goodbye", "", false),
        Ancorit.locate(unitsJson, "Goodbye"));
    String queries = "[{\"context\":\"Hello world\",\"value\":\"world\"},{\"context\":\"Goodbye\"}]";
    assertEquals(Locator.locateMany(unitsJson, queries), Ancorit.locateMany(unitsJson, queries));
  }

  @Test
  void nativeModeCanBeExplicitlyForcedToPureJava() throws Exception {
    boolean original = NativeAncorit.isUsingNative();
    try {
      NativeAncorit.setUseNative(false);
      assertFalse(NativeAncorit.isUsingNative());

      String unitsJson =
          "[{\"text\":\"hello world\",\"kind\":\"offset\",\"offset_start\":0,\"offset_end\":11,\"source_index\":0}]";
      String markdown = "Hello world.";
      String nativeApiResult = NativeAncorit.annotate(markdown, unitsJson);
      String pure = Ancorit.annotate(markdown, Locator.parseUnits(unitsJson));
      assertEquals(MAPPER.writeValueAsString(pure), nativeApiResult);
      assertEquals(
          Locator.locate(unitsJson, "hello world", "", true),
          NativeAncorit.locate(unitsJson, "hello world", "", true));
      assertEquals(
          Locator.locateMany(unitsJson, "[{\"context\":\"hello world\"}]"),
          NativeAncorit.locateMany(unitsJson, "[{\"context\":\"hello world\"}]"));
    } finally {
      NativeAncorit.setUseNative(original);
    }
  }
  @Test
  void nativeFallbackMatchesRustWireEncodingAndCStringTruncation() throws Exception {
    String units =
        "[{\"text\":\"hello\",\"kind\":\"offset\",\"offset_start\":0,\"offset_end\":5,\"source_index\":0}]";
    boolean original = NativeAncorit.isUsingNative();
    try {
      NativeAncorit.setUseNative(false);
      assertEquals(
          "\"<span data-location=\\\"offset:0,5\\\">hello</span>\\u0001\\u001f\"",
          NativeAncorit.annotate("hello\u0001\u001f", units));
      assertEquals(
          NativeAncorit.annotate("hello", units),
          NativeAncorit.annotate("hello\u0000world", units));
      assertThrows(
          IllegalArgumentException.class,
          () -> NativeAncorit.locate("[] trailing", "x", "", false));
      assertThrows(
          IllegalArgumentException.class,
          () -> NativeAncorit.locate("[]", "x", "", false));
      assertEquals("[]", Locator.locate("[]", "x", "", false));
    } finally {
      NativeAncorit.setUseNative(original);
    }
  }

}
