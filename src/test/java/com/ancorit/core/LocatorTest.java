package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ancorit.nativeffi.NativeAncorit;
import com.ancorit.ocr.AzureLayout;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 验证纯 Java 的 {@link Locator} 与 Rust FFI（{@link NativeAncorit}）1:1 对齐。
 *
 * <p>用 200 字段的媒体发布 fixture：逐个字段断言 Java Locator 定位到的
 * source_index 精确命中期望值，并对代表性字段断言 Java Locator 的完整 JSON
 * 输出与 Rust FFI 逐字节一致（覆盖 score/coverage/text/bbox 细化）。
 */
class LocatorTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static String readFixture(String name) throws Exception {
    Path base = Path.of("../anchorit-rs/tests/fixtures");
    return Files.readString(base.resolve(name));
  }

  private static String unitsJson() throws Exception {
    return AzureLayout.toUnitsJson(readFixture("media_release_2025_layout_result.json"));
  }

  private static List<Integer> indicesOf(JsonNode arr) {
    List<Integer> idx = new ArrayList<>();
    for (JsonNode it : arr) {
      idx.add(it.path("source_index").asInt(-1));
    }
    return idx;
  }

  private static List<Integer> expectedOf(JsonNode extraction) {
    List<Integer> out = new ArrayList<>();
    for (JsonNode x : extraction.path("expected")) {
      out.add(x.asInt());
    }
    return out;
  }

  @Test
  void locate200FieldsMatchExpected() throws Exception {
    JsonNode exs =
        MAPPER.readTree(readFixture("media_release_extractions.json")).path("extractions");
    String units = unitsJson();

    int checked = 0;
    for (JsonNode e : exs) {
      String context = e.path("context").asText();
      String value = e.path("value").asText();
      String result = Locator.locate(units, context, value, true);
      List<Integer> got = indicesOf(MAPPER.readTree(result));
      List<Integer> expected = expectedOf(e);
      assertEquals(
          expected,
          got,
          "字段 " + e.path("field").asText() + ": value=" + value + " context=" + context);
      checked++;
    }
    assertEquals(200, checked, "应覆盖 200 个字段");
  }

  @Test
  void locateMatchesRustFfiExactly() throws Exception {
    JsonNode exs =
        MAPPER.readTree(readFixture("media_release_extractions.json")).path("extractions");
    String units = unitsJson();

    // 抽代表性字段：跨词、单 word 精确 bbox、短 value 聚焦 context、长 context。
    String[] sampleFields = {"date_001", "phrase_004", "pct_010", "amt_020", "acro_199"};
    int compared = 0;
    for (JsonNode e : exs) {
      String field = e.path("field").asText();
      boolean match = false;
      for (String f : sampleFields) {
        if (f.equals(field)) {
          match = true;
          break;
        }
      }
      if (!match) {
        continue;
      }
      String context = e.path("context").asText();
      String value = e.path("value").asText();

      JsonNode java = MAPPER.readTree(Locator.locate(units, context, value, true));
      JsonNode ffi = MAPPER.readTree(NativeAncorit.locate(units, context, value, true));
      assertEquals(ffi, java, "字段 " + field + " 的 Java Locator 输出应与 Rust FFI 完全一致");
      compared++;
    }
    assertEquals(sampleFields.length, compared, "抽样的字段应全部比较");
  }

  @Test
  void locateManyMatchesRustFfiExactly() throws Exception {
    JsonNode exs =
        MAPPER.readTree(readFixture("media_release_extractions.json")).path("extractions");
    String units = unitsJson();

    // 批量查询：全部 200 个字段，precise=true。
    StringBuilder q = new StringBuilder("[");
    int n = 0;
    for (JsonNode e : exs) {
      if (n++ > 0) {
        q.append(',');
      }
      q.append("{\"context\":")
          .append(MAPPER.writeValueAsString(e.path("context").asText()))
          .append(",\"value\":")
          .append(MAPPER.writeValueAsString(e.path("value").asText()))
          .append(",\"precise\":true}");
    }
    q.append(']');

    JsonNode java = MAPPER.readTree(Locator.locateMany(units, q.toString()));
    JsonNode ffi = MAPPER.readTree(NativeAncorit.locateMany(units, q.toString()));
    assertEquals(ffi, java, "批量 locateMany 的 Java Locator 输出应与 Rust FFI 完全一致");
  }
}
