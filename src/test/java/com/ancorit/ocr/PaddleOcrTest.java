package com.ancorit.ocr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** PaddleOCR adapter matches Rust {@code main.rs::paddleocr_to_units}. */
class PaddleOcrTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void normalizesByPageExtentIntoThousandSpace() throws Exception {
    String json =
        """
        {"documents":[{"metadata":{"page_number":1,"blocks":[
          {"text":"Zhang San","bbox":{"x":58,"y":72,"width":79,"height":38}},
          {"text":"  Location  ","bbox":{"x":52,"y":120,"width":366,"height":45}},
          {"text":"   ","bbox":{"x":0,"y":0,"width":1,"height":1}}
        ]}}]}""";
    JsonNode units = MAPPER.readTree(PaddleOcr.toUnitsJson(json));
    assertEquals(2, units.size());
    JsonNode a = units.get(0);
    assertEquals("Zhang San", a.path("text").asText());
    assertEquals("bbox", a.path("kind").asText());
    assertEquals(436, a.path("top").asInt());
    assertEquals(139, a.path("left").asInt());
    assertEquals(667, a.path("bottom").asInt());
    assertEquals(328, a.path("right").asInt());
    assertEquals(0, a.path("source_index").asInt());

    JsonNode b = units.get(1);
    assertEquals("Location", b.path("text").asText());
    assertEquals(727, b.path("top").asInt());
    assertEquals(124, b.path("left").asInt());
    assertEquals(1000, b.path("bottom").asInt());
    assertEquals(1000, b.path("right").asInt());
  }

  @Test
  void defaultsAndStrictInput() throws Exception {
    String json =
        "{\"documents\":[{\"metadata\":{\"blocks\":[{\"text\":\"x\",\"bbox\":{\"x\":0,\"y\":0,\"width\":2,\"height\":4}}]}}]}";
    JsonNode units = MAPPER.readTree(PaddleOcr.toUnitsJson(json));
    assertEquals(1, units.size());
    assertEquals(0, units.get(0).path("source_index").asInt());
    assertEquals(0, units.get(0).path("top").asInt());
    assertEquals(0, units.get(0).path("left").asInt());
    assertEquals(1000, units.get(0).path("bottom").asInt());
    assertEquals(1000, units.get(0).path("right").asInt());

    assertThrows(IllegalArgumentException.class, () -> PaddleOcr.toUnitsJson("{} trailing"));
    assertThrows(IllegalArgumentException.class, () -> PaddleOcr.toUnitsJson(""));
  }
}
