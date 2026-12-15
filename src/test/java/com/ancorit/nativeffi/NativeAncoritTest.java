package com.ancorit.nativeffi;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** 覆盖 Time（时间戳文本）与 Cell（电子表格）两种 location 的定位。 */
class NativeAncoritTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static JsonNode locate(String units, String context, String value, boolean precise)
      throws Exception {
    return MAPPER.readTree(NativeAncorit.locate(units, context, value, precise));
  }

  @Test
  void locateTimeBlockLevel() throws Exception {
    String units =
        """
        [
          {"text":"welcome everyone","kind":"time","start_ms":0,"end_ms":1500,"source_index":0},
          {"text":"we shipped the dashboard","kind":"time","start_ms":1500,"end_ms":4000,"source_index":1},
          {"text":"next quarter","kind":"time","start_ms":4000,"end_ms":5200,"source_index":2}
        ]""";
    JsonNode arr = locate(units, "we shipped the dashboard", "", false);
    assertEquals(1, arr.size());
    assertEquals("time", arr.get(0).path("kind").asText());
    assertEquals(1500, arr.get(0).path("start_ms").asInt());
    assertEquals(4000, arr.get(0).path("end_ms").asInt());
  }

  @Test
  void locateTimeSpansMultipleUnits() throws Exception {
    String units =
        """
        [
          {"text":"welcome everyone","kind":"time","start_ms":0,"end_ms":1500,"source_index":0},
          {"text":"we shipped the dashboard","kind":"time","start_ms":1500,"end_ms":4000,"source_index":1},
          {"text":"next quarter","kind":"time","start_ms":4000,"end_ms":5200,"source_index":2}
        ]""";
    // context 跨前两个 unit，块级应返回两个时间片段
    JsonNode arr = locate(units, "welcome everyone we shipped", "", false);
    assertEquals(2, arr.size());
    assertEquals(0, arr.get(0).path("start_ms").asInt());
    assertEquals(1500, arr.get(0).path("end_ms").asInt());
    assertEquals(1500, arr.get(1).path("start_ms").asInt());
    assertEquals(4000, arr.get(1).path("end_ms").asInt());
  }

  @Test
  void locateTimeValueLevel() throws Exception {
    String units =
        """
        [
          {"text":"welcome everyone","kind":"time","start_ms":0,"end_ms":1500,"source_index":0},
          {"text":"we shipped the dashboard","kind":"time","start_ms":1500,"end_ms":4000,"source_index":1}
        ]""";
    // value 命中第二个 unit；Time 没有值级细化，返回该 unit 的完整时间戳
    JsonNode arr = locate(units, "we shipped the dashboard", "dashboard", true);
    assertEquals(1, arr.size());
    assertEquals(1, arr.get(0).path("source_index").asInt());
    assertEquals(1500, arr.get(0).path("start_ms").asInt());
    assertEquals(4000, arr.get(0).path("end_ms").asInt());
  }

  @Test
  void locateCellValue() throws Exception {
    String units =
        """
        [
          {"text":"姓名","kind":"cell","sheet":"Sheet1","row":0,"col":0,"end_row":1,"end_col":1,"source_index":0},
          {"text":"陈翔","kind":"cell","sheet":"Sheet1","row":0,"col":1,"end_row":1,"end_col":2,"source_index":1},
          {"text":"电话","kind":"cell","sheet":"Sheet1","row":1,"col":0,"end_row":2,"end_col":1,"source_index":2},
          {"text":"18665020931","kind":"cell","sheet":"Sheet1","row":1,"col":1,"end_row":2,"end_col":2,"source_index":3}
        ]""";
    JsonNode arr = locate(units, "18665020931", "18665020931", true);
    assertEquals(1, arr.size());
    assertEquals("cell", arr.get(0).path("kind").asText());
    assertEquals("Sheet1", arr.get(0).path("sheet").asText());
    assertEquals(1, arr.get(0).path("row").asInt());
    assertEquals(1, arr.get(0).path("col").asInt());
    assertEquals(2, arr.get(0).path("end_row").asInt());
    assertEquals(2, arr.get(0).path("end_col").asInt());
  }

  @Test
  void locateCellSpansMultipleCells() throws Exception {
    String units =
        """
        [
          {"text":"姓名","kind":"cell","sheet":"Sheet1","row":0,"col":0,"end_row":1,"end_col":1,"source_index":0},
          {"text":"陈翔","kind":"cell","sheet":"Sheet1","row":0,"col":1,"end_row":1,"end_col":2,"source_index":1},
          {"text":"电话","kind":"cell","sheet":"Sheet1","row":1,"col":0,"end_row":2,"end_col":1,"source_index":2},
          {"text":"18665020931","kind":"cell","sheet":"Sheet1","row":1,"col":1,"end_row":2,"end_col":2,"source_index":3}
        ]""";
    // context 跨前两个单元格（第 0 行），块级应返回两个 cell
    JsonNode arr = locate(units, "姓名陈翔", "", false);
    assertEquals(2, arr.size());
    assertEquals(0, arr.get(0).path("row").asInt());
    assertEquals(0, arr.get(0).path("col").asInt());
    assertEquals(0, arr.get(1).path("row").asInt());
    assertEquals(1, arr.get(1).path("col").asInt());
  }
}
