package com.ancorit.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.Ancorit;
import com.ancorit.core.OffsetLocation;
import com.ancorit.core.TextUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlainTextBackendTest {

  @Test
  void fromLines() {
    List<TextUnit> units = PlainTextBackend.fromLines("hello\nworld");
    assertEquals(2, units.size());
    assertEquals("hello", units.get(0).text());
    assertEquals(new OffsetLocation(0, 5), units.get(0).location());
    assertEquals("world", units.get(1).text());
    assertEquals(new OffsetLocation(6, 11), units.get(1).location());
    assertEquals(0, units.get(0).sourceIndex());
  }

  @Test
  void fromLinesSkipsBlankAndTrimsWhitespace() {
    List<TextUnit> units = PlainTextBackend.fromLines("  hello  \n\n  world");
    assertEquals(2, units.size());
    assertEquals("hello", units.get(0).text());
    assertEquals(new OffsetLocation(2, 7), units.get(0).location());
    assertEquals("world", units.get(1).text());
  }

  @Test
  void fromLinesHandlesCrlf() {
    List<TextUnit> units = PlainTextBackend.fromLines("a\r\nb");
    assertEquals(2, units.size());
    assertEquals("a", units.get(0).text());
    assertEquals(new OffsetLocation(0, 1), units.get(0).location());
    assertEquals("b", units.get(1).text());
    assertEquals(new OffsetLocation(3, 4), units.get(1).location());
  }

  @Test
  void fromParagraphs() {
    List<TextUnit> units = PlainTextBackend.fromParagraphs("para one\n\npara two");
    assertEquals(2, units.size());
    assertEquals("para one", units.get(0).text());
    assertEquals(new OffsetLocation(0, 8), units.get(0).location());
    assertEquals("para two", units.get(1).text());
    assertEquals(new OffsetLocation(10, 18), units.get(1).location());
  }

  @Test
  void endToEnd() {
    List<TextUnit> units = PlainTextBackend.fromLines("hello\nworld");
    String markdown = "Hello\nWorld";
    String anchored = Ancorit.annotate(markdown, units);
    assertTrue(anchored.contains("data-location=\"offset:0,5\""));
    assertTrue(anchored.contains("data-location=\"offset:6,11\""));
  }
}
