package com.ancorit.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Edge cases for the five backends. */
class BackendEdgeTest {

  @Test
  void audioEmptyJson() throws Exception {
    assertTrue(TimeSeriesBackend.fromWhisper("{}").isEmpty());
    assertTrue(TimeSeriesBackend.fromWhisper("[]").isEmpty());
  }

  @Test
  void audioWordLevelEmpty() throws Exception {
    assertTrue(TimeSeriesBackend.fromWhisper("{\"segments\":[{\"words\":[]}]}", TimeSeriesBackend.Level.WORD).isEmpty());
  }

  @Test
  void pdfEmptyRects() throws Exception {
    assertTrue(VisualBackend.fromRects("[]").isEmpty());
  }

  @Test
  void pdfBadLayoutThrows() {
    assertThrows(
        IllegalArgumentException.class,
        () -> VisualBackend.makeBBox(List.of(1.0, 2.0, 3.0, 4.0), "xyz", 1.0));
  }

  @Test
  void pdfBadCoordCountThrows() {
    assertThrows(
        IllegalArgumentException.class,
        () -> VisualBackend.makeBBox(List.of(1.0, 2.0, 3.0), "tlbr", 1.0));
  }

  @Test
  void spreadsheetEmpty() throws Exception {
    assertTrue(SpreadsheetBackend.fromCells("[]").isEmpty());
  }

  @Test
  void htmlEmpty() {
    assertTrue(TreeBackend.fromHtml("").isEmpty());
    assertTrue(TreeBackend.fromHtml("<html><body></body></html>").isEmpty());
  }

  @Test
  void htmlScriptOnly() {
    assertTrue(TreeBackend.fromHtml("<script>var x=1;</script><style>p{}</style>").isEmpty());
  }

  @Test
  void plainTextEmpty() {
    assertTrue(PlainTextBackend.fromLines("").isEmpty());
    assertTrue(PlainTextBackend.fromParagraphs("").isEmpty());
  }

  @Test
  void plainTextOnlyWhitespace() {
    assertTrue(PlainTextBackend.fromLines("\n\n  \n").isEmpty());
    assertTrue(PlainTextBackend.fromParagraphs("  \n\n  ").isEmpty());
  }

  @Test
  void pdfDocumentAiEmpty() throws Exception {
    assertTrue(VisualBackend.fromGoogleDocumentAi("{\"pages\":[]}").isEmpty());
  }

  @Test
  void spreadsheetMissingFieldsDefaults() throws Exception {
    // row/col default to 0, sheet defaults to "Sheet1"
    var units = SpreadsheetBackend.fromCells("[{\"text\":\"x\"}]");
    assertEquals(1, units.size());
    assertEquals("x", units.get(0).text());
    assertEquals(0, units.get(0).sourceIndex());
  }
}
