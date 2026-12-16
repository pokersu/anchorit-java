package com.ancorit.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ancorit.core.BBoxLocation;
import com.ancorit.core.TextUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

class VisualBackendTest {

  @Test
  void fromRects() throws Exception {
    String json = """
        [{"text": "hello", "page": 0, "rect": [10, 20, 30, 40]},
         {"text": "world", "page": 1, "rect": [50, 60, 70, 80]}]
        """;
    List<TextUnit> units = VisualBackend.fromRects(json);
    assertEquals(2, units.size());
    assertEquals("hello", units.get(0).text());
    assertEquals(new BBoxLocation(10, 20, 30, 40), units.get(0).location());
    assertEquals(0, units.get(0).sourceIndex());
    assertEquals(1, units.get(1).sourceIndex());
  }

  @Test
  void fromRectsLtrbWithScale() throws Exception {
    String json = """
        [{"text": "hi", "page": 0, "rect": [0.2, 0.1, 0.4, 0.3]}]
        """;
    // rect = [left, top, right, bottom] in 0-1; scale to 0-1000
    List<TextUnit> units = VisualBackend.fromRectsWith(json, "ltrb", 1000.0);
    assertEquals(new BBoxLocation(100, 200, 300, 400), units.get(0).location());
  }

  @Test
  void fromRectsLtwh() throws Exception {
    // left=120, top=52, width=760, height=16
    BBoxLocation box = VisualBackend.makeBBox(List.of(120.0, 52.0, 760.0, 16.0), "ltwh", 1.0);
    assertEquals(new BBoxLocation(52, 120, 68, 880), box);
  }

  @Test
  void fromGoogleDocumentAi() throws Exception {
    String json = """
        {"text": "Hello world",
         "pages": [{"pageNumber": 1, "blocks": [{"paragraphs": [{"lines": [
           {"layout": {"boundingPoly": {"normalizedVertices": [
              {"x": 0.1, "y": 0.05}, {"x": 0.9, "y": 0.05}, {"x": 0.9, "y": 0.08}, {"x": 0.1, "y": 0.08}]},
              "textAnchor": {"textSegments": [{"startIndex": "0", "endIndex": "11"}]}}}
         ]}]}]}]}
        """;
    List<TextUnit> units = VisualBackend.fromGoogleDocumentAi(json);
    assertEquals(1, units.size());
    assertEquals("Hello world", units.get(0).text());
    assertEquals(0, units.get(0).sourceIndex());
    assertEquals(new BBoxLocation(50, 100, 80, 900), units.get(0).location());
  }
}
