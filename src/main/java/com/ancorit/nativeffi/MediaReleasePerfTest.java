package com.ancorit.nativeffi;

import com.ancorit.ocr.AzureLayout;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * ACME 200 字段性能测试：在 Java 侧通过 FFM 调用 Rust 库，对比两种调用方式。
 *
 * <ul>
 *   <li>{@code locateMany}：units 只解析一次，200 个查询批量处理（1 次 FFI 调用）。
 *   <li>{@code locate}：逐个调用 200 次（每次都要重新解析 1701 词的 units JSON）。
 * </ul>
 *
 * 两种方式的结果都应与 fixtures/media_release_extractions.json 里的期望 source_index 一致。
 *
 * <p>运行：{@code mvn -q compile} 后，用 {@code --enable-preview
 * --enable-native-access=ALL-UNNAMED} 执行本类 main。
 */
public final class MediaReleasePerfTest {

  private MediaReleasePerfTest() {}

  public static void main(String[] args) throws Exception {
    Path base = Path.of(args.length > 0 ? args[0] : "../anchorit-rs/tests/fixtures");
    ObjectMapper m = new ObjectMapper();

    String azureJson =
        Files.readString(base.resolve("media_release_2025_layout_result.json"));
    JsonNode exs = m.readTree(base.resolve("media_release_extractions.json").toFile()).path("extractions");
    int n = exs.size();

    String unitsJson = AzureLayout.toUnitsJson(azureJson);

    // locateMany 的 queries 格式：[{"context","value"}, ...]
    ArrayNode queries = m.createArrayNode();
    for (JsonNode e : exs) {
      ObjectNode q = queries.addObject();
      q.put("context", e.path("context").asText());
      q.put("value", e.path("value").asText());
      // Rust 侧 LocateQuery.precise 默认 false，必须显式开词级定位，才能与逐次 locate 对齐。
      q.put("precise", true);
    }
    String queriesJson = m.writeValueAsString(queries);

    System.out.println("字段数: " + n);

    // 预热（JIT）
    NativeAncorit.locateMany(unitsJson, queriesJson);
    for (int i = 0; i < 3; i++) {
      NativeAncorit.locate(
          unitsJson, exs.get(0).path("context").asText(), exs.get(0).path("value").asText(), true);
    }

    // 1) 批量 locateMany
    long t0 = System.nanoTime();
    String batchResult = NativeAncorit.locateMany(unitsJson, queriesJson);
    long t1 = System.nanoTime();
    double batchMs = (t1 - t0) / 1e6;

    // 2) 逐个 locate
    List<String> singleResults = new ArrayList<>(n);
    long t2 = System.nanoTime();
    for (JsonNode e : exs) {
      singleResults.add(
          NativeAncorit.locate(
              unitsJson, e.path("context").asText(), e.path("value").asText(), true));
    }
    long t3 = System.nanoTime();
    double loopMs = (t3 - t2) / 1e6;

    System.out.printf("locateMany（批量 1 次）: %.1f ms  →  %.3f ms/字段%n", batchMs, batchMs / n);
    System.out.printf("locate（逐个 %d 次）: %.1f ms  →  %.3f ms/字段%n", n, loopMs, loopMs / n);
    System.out.printf("批量是逐次的 %.1f 倍快%n", loopMs / batchMs);

    // 3) 正确性验证：两种方式都应与 expected 的 source_index 一致
    int batchMismatch = verifyBatch(m, batchResult, exs);
    int singleMismatch = verifySingle(m, singleResults, exs);
    System.out.println();
    System.out.println(
        "批量结果 source_index 与 expected 不一致的字段数: " + batchMismatch + " / " + n);
    System.out.println(
        "逐次结果 source_index 与 expected 不一致的字段数: " + singleMismatch + " / " + n);
  }

  private static int verifyBatch(ObjectMapper m, String batchResult, JsonNode exs) throws Exception {
    JsonNode arr = m.readTree(batchResult);
    int mismatch = 0;
    for (int i = 0; i < exs.size(); i++) {
      List<Integer> got = indicesOf(arr.get(i).path("matches"));
      List<Integer> expected = intList(exs.get(i).path("expected"));
      if (!got.equals(expected)) {
        mismatch++;
      }
    }
    return mismatch;
  }

  private static int verifySingle(ObjectMapper m, List<String> singleResults, JsonNode exs)
      throws Exception {
    int mismatch = 0;
    for (int i = 0; i < exs.size(); i++) {
      JsonNode arr = m.readTree(singleResults.get(i));
      List<Integer> got = indicesOf(arr);
      List<Integer> expected = intList(exs.get(i).path("expected"));
      if (!got.equals(expected)) {
        mismatch++;
      }
    }
    return mismatch;
  }

  private static List<Integer> indicesOf(JsonNode arr) {
    List<Integer> idx = new ArrayList<>();
    if (arr != null) {
      for (JsonNode it : arr) {
        idx.add(it.path("source_index").asInt(-1));
      }
    }
    return idx;
  }

  private static List<Integer> intList(JsonNode arr) {
    List<Integer> out = new ArrayList<>();
    for (JsonNode x : arr) {
      out.add(x.asInt());
    }
    return out;
  }
}
