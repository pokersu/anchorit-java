package com.ancorit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.core.Locator;
import com.ancorit.nativeffi.NativeAncorit;
import com.ancorit.ocr.AzureLayout;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 1:1 parity checks between the pure-Java pipeline and anchorit-rs.
 *
 * <p>When the native library is available, {@link NativeAncorit} calls Rust and this
 * test compares Rust vs pure Java. With {@code -Dancorit.native.disabled=true} (or
 * no dylib) both sides run the pure-Java implementation and the same assertions
 * still hold, proving the Java side works without the dynamic library.
 */
class ParityTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static String readFixture(String name) throws Exception {
    Path base = Path.of("../anchorit-rs/tests/fixtures");
    return Files.readString(base.resolve(name));
  }

  private static void assertAnnotateParity(String markdown, String unitsJson) throws Exception {
    // NativeAncorit.annotate returns a JSON-encoded string (same as the FFI), while
    // Ancorit.annotate returns the raw annotated Markdown.
    String nativeJson = NativeAncorit.annotate(markdown, unitsJson);
    String nativeDecoded = MAPPER.readValue(nativeJson, String.class);
    String javaOut = Ancorit.annotate(markdown, Locator.parseUnits(unitsJson));
    assertEquals(nativeDecoded, javaOut, "annotate output mismatch\nmarkdown=" + markdown);
    assertEquals(nativeJson, MAPPER.writeValueAsString(javaOut), "annotate JSON encoding mismatch");
  }

  @Test
  void annotateBasicParity() throws Exception {
    String units =
        """
        [
          {"text":"Hello world","kind":"bbox","top":10,"left":10,"bottom":20,"right":200,"source_index":0},
          {"text":"Goodbye","kind":"bbox","top":30,"left":10,"bottom":40,"right":200,"source_index":1}
        ]""";
    assertAnnotateParity("Hello world. Goodbye.", units);
  }

  @Test
  void annotatePageFragmentsParity() throws Exception {
    String units =
        """
        [
          {"text":"Hello","kind":"bbox","top":10,"left":10,"bottom":20,"right":60,"source_index":0},
          {"text":"World","kind":"bbox","top":10,"left":10,"bottom":20,"right":60,"source_index":1}
        ]""";
    assertAnnotateParity("Hello <!--page--> World", units);
    assertAnnotateParity("Hello <!--page--> World <!--page--> again", units);
  }

  @Test
  void annotateUnicodeParity() throws Exception {
    String units =
        """
        [
          {"text":"你好世界","kind":"bbox","top":10,"left":10,"bottom":20,"right":60,"source_index":0},
          {"text":"北京欢迎你","kind":"time","start_ms":0,"end_ms":1200,"source_index":1}
        ]""";
    assertAnnotateParity("你好世界，北京欢迎你。", units);
    assertAnnotateParity("你好世界！北京欢迎你！", units);
  }

  @Test
  void annotateMathAndKindsParity() throws Exception {
    String units =
        """
        [
          {"text":"start x","kind":"bbox","top":10,"left":10,"bottom":20,"right":100,"source_index":0},
          {"text":"end","kind":"offset","offset_start":0,"offset_end":3,"source_index":1},
          {"text":"cell value","kind":"cell","sheet":"S1","row":0,"col":0,"end_row":1,"end_col":1,"source_index":2},
          {"text":"node","kind":"selector","selector":"p:nth-child(2)","source_index":3}
        ]""";
    assertAnnotateParity(
        "start $x^2$ end and cell value and node", units);
    assertAnnotateParity("start $$y$$ end, cell value, node", units);
  }

  @Test
  void annotateWithRealOcrFixtureParity() throws Exception {
    String azure = readFixture("resume_layout_result.json");
    String units = AzureLayout.toUnitsJson(azure);
    // Markdown derived from the resume fixture content: feed document text as markdown
    // with some light formatting so the engine has to align many word units.
    JsonNode root = MAPPER.readTree(azure);
    String content = root.path("content").asText("");
    String markdown = content.replace("\r", "").replace("\n", "\n\n");
    assertAnnotateParity(markdown, units);
  }

  @Test
  void locateAll200FieldsAcrossCoverageParity() throws Exception {
    JsonNode exs =
        MAPPER.readTree(readFixture("media_release_extractions.json")).path("extractions");
    String units = AzureLayout.toUnitsJson(readFixture("media_release_2025_layout_result.json"));

    double[] thresholds = {0.0, 0.3, 0.5, 0.8, 1.0};
    ArrayNode queries = MAPPER.createArrayNode();
    for (JsonNode e : exs) {
      for (double cov : thresholds) {
        ObjectNode q = queries.addObject();
        q.put("context", e.path("context").asText());
        q.put("value", e.path("value").asText());
        q.put("precise", true);
        q.put("value_coverage", cov);
      }
      ObjectNode q = queries.addObject();
      q.put("context", e.path("context").asText());
      q.put("value", e.path("value").asText());
      q.put("precise", false);
    }

    String queriesJson = queries.toString();
    String javaRaw = Locator.locateMany(units, queriesJson);
    String ffiRaw = NativeAncorit.locateMany(units, queriesJson);
    assertEquals(MAPPER.readTree(ffiRaw), MAPPER.readTree(javaRaw), "locateMany parity failed across thresholds/precise");
    assertEquals(ffiRaw, javaRaw, "locateMany raw JSON differs");
  }

  @Test
  void locateOffsetRefinementParity() throws Exception {
    String units =
        """
        [
          {"text":"订单号：LM-8891 联系人：张三","kind":"offset","offset_start":0,"offset_end":22,"source_index":0},
          {"text":"总金额：1,234.56 元","kind":"offset","offset_start":22,"offset_end":40,"source_index":1},
          {"text":"🚀发射时间 2025-12-16","kind":"offset","offset_start":40,"offset_end":65,"source_index":2}
        ]""";
    String[][] cases = {
      {"订单号：LM-8891 联系人：张三", "张三"},
      {"总金额：1,234.56 元", "1,234.56"},
      {"发射时间 2025-12-16", "2025-12-16"},
      {"订单号：LM-8891 联系人：张三", ""},
    };
    for (String[] c : cases) {
      for (boolean precise : new boolean[] {true, false}) {
        for (double cov : new double[] {0.5, 0.8, 0.9}) {
          JsonNode java =
              MAPPER.readTree(Locator.locate(units, c[0], c[1], precise, cov));
          JsonNode ffi =
              MAPPER.readTree(NativeAncorit.locate(units, c[0], c[1], precise, cov));
          assertEquals(ffi, java, "offset locate mismatch: " + c[0] + " / " + c[1]);
        }
      }
    }
    // Value-level offset refinement must map to char offsets inside the matched unit.
    JsonNode res =
        MAPPER.readTree(Locator.locate(units, "总金额：1,234.56 元", "1,234.56", true));
    assertEquals(1, res.size());
    assertEquals("offset", res.get(0).path("kind").asText());
    assertEquals(4, res.get(0).path("offset_start").asInt());
    assertEquals(12, res.get(0).path("offset_end").asInt());
  }

  @Test
  void locateAllKindsParity() throws Exception {
    String units =
        """
        [
          {"text":"first time slot","kind":"time","start_ms":0,"end_ms":1500,"source_index":0},
          {"text":"second time slot","kind":"time","start_ms":1500,"end_ms":3000,"source_index":1},
          {"text":"visual block text","kind":"bbox","top":10,"left":20,"bottom":30,"right":400,"source_index":2},
          {"text":"cell alpha","kind":"cell","sheet":"Sheet1","row":0,"col":0,"end_row":1,"end_col":1,"source_index":3},
          {"text":"selector text","kind":"selector","selector":"div#main > p","source_index":4},
          {"text":"offset text","kind":"offset","offset_start":0,"offset_end":11,"source_index":5}
        ]""";
    String[][] cases = {
      {"first time slot second time slot", ""},
      {"visual block text", "block"},
      {"cell alpha", "alpha"},
      {"selector text", "selector"},
      {"offset text", "text"},
    };
    for (String[] c : cases) {
      for (boolean precise : new boolean[] {true, false}) {
        JsonNode java = MAPPER.readTree(Locator.locate(units, c[0], c[1], precise));
        JsonNode ffi = MAPPER.readTree(NativeAncorit.locate(units, c[0], c[1], precise));
        assertEquals(ffi, java, "kind locate mismatch: " + c[0]);
      }
    }
  }

  @Test
  void locateManyDefaultsParity() throws Exception {
    String units =
        """
        [
          {"text":"alpha beta gamma","kind":"bbox","top":10,"left":20,"bottom":30,"right":400,"source_index":0},
          {"text":"delta epsilon","kind":"bbox","top":40,"left":20,"bottom":50,"right":400,"source_index":1}
        ]""";
    String queries =
        """
        [
          {"context":"alpha beta gamma"},
          {"context":"alpha beta gamma","value":"beta"},
          {"context":"alpha beta gamma","value":"gamma","precise":true},
          {"context":"delta epsilon","value":"delta","precise":true,"value_coverage":1.0}
        ]""";
    JsonNode java = MAPPER.readTree(Locator.locateMany(units, queries));
    JsonNode ffi = MAPPER.readTree(NativeAncorit.locateMany(units, queries));
    assertEquals(ffi, java);
  }

  @Test
  void fallbackToContextParity() throws Exception {
    String units =
        """
        [
          {"text":"alpha beta gamma","kind":"offset","offset_start":0,"offset_end":16,"source_index":0},
          {"text":" delta epsilon","kind":"offset","offset_start":16,"offset_end":30,"source_index":1}
        ]""";
    String context = "alpha beta gamma delta epsilon";

    for (boolean precise : new boolean[] {true, false}) {
      for (boolean fallback : new boolean[] {true, false}) {
        JsonNode java = MAPPER.readTree(Locator.locate(units, context, "zzzzzz", precise, fallback));
        JsonNode ffi = MAPPER.readTree(NativeAncorit.locate(units, context, "zzzzzz", precise, fallback));
        assertEquals(ffi, java, "fallback parity mismatch precise=" + precise + " fallback=" + fallback);
        JsonNode javaCov =
            MAPPER.readTree(Locator.locate(units, context, "zzzzzz", precise, 0.8, fallback));
        JsonNode ffiCov =
            MAPPER.readTree(NativeAncorit.locate(units, context, "zzzzzz", precise, 0.8, fallback));
        assertEquals(ffiCov, javaCov, "fallback+coverage parity mismatch precise=" + precise + " fallback=" + fallback);
      }
    }

    // Value uncertain: fallback=true → context block-level matches; false → empty.
    assertEquals(2, MAPPER.readTree(Locator.locate(units, context, "zzzzzz", true, true)).size());
    assertEquals(0, MAPPER.readTree(Locator.locate(units, context, "zzzzzz", true, false)).size());
    assertEquals(2, MAPPER.readTree(NativeAncorit.locate(units, context, "zzzzzz", true, true)).size());
    assertEquals(0, MAPPER.readTree(NativeAncorit.locate(units, context, "zzzzzz", true, false)).size());

    // Value certain: both flags return the same refined match.
    JsonNode a = MAPPER.readTree(Locator.locate(units, context, "delta", true, true));
    JsonNode b = MAPPER.readTree(Locator.locate(units, context, "delta", true, false));
    assertEquals(a, b);
    assertEquals(1, a.size());

    // Batch: fallback_to_context omitted defaults to true; explicit false returns empty matches.
    String queries =
        """
        [
          {"context":"alpha beta gamma delta epsilon","value":"zzzzzz","precise":true},
          {"context":"alpha beta gamma delta epsilon","value":"zzzzzz","precise":true,"fallback_to_context":true},
          {"context":"alpha beta gamma delta epsilon","value":"zzzzzz","precise":true,"fallback_to_context":false},
          {"context":"alpha beta gamma delta epsilon","value":"delta","precise":true,"fallback_to_context":false}
        ]""";
    JsonNode javaMany = MAPPER.readTree(Locator.locateMany(units, queries));
    JsonNode ffiMany = MAPPER.readTree(NativeAncorit.locateMany(units, queries));
    assertEquals(ffiMany, javaMany);
    assertEquals(2, javaMany.get(0).path("matches").size());
    assertEquals(2, javaMany.get(1).path("matches").size());
    assertEquals(0, javaMany.get(2).path("matches").size());
    assertEquals(1, javaMany.get(3).path("matches").size());
  }

  @Test
  void errorParity() {
    String badUnits = "{\"not\":\"an array\"}";
    assertThrows(IllegalArgumentException.class, () -> NativeAncorit.locate(badUnits, "a", "b", true));
    assertThrows(IllegalArgumentException.class, () -> Locator.locate(badUnits, "a", "b", true));

    String missingField = "[{\"text\":\"x\",\"kind\":\"bbox\",\"top\":1,\"left\":2,\"bottom\":3,\"source_index\":0}]";
    assertThrows(IllegalArgumentException.class, () -> NativeAncorit.locate(missingField, "x", "", true));
    assertThrows(IllegalArgumentException.class, () -> Locator.locate(missingField, "x", "", true));
  }

  @Test
  void locateManyEmptyUnitsParity() throws Exception {
    String queries = "[{\"context\":\"anything\",\"value\":\"thing\"}]";
    JsonNode java = MAPPER.readTree(Locator.locateMany("[]", queries));
    JsonNode ffi = MAPPER.readTree(NativeAncorit.locateMany("[]", queries));
    assertEquals(ffi, java);
    assertTrue(java.get(0).path("matches").isEmpty());
  }
}
