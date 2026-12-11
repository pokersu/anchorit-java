package com.ancorit.nativeffi;

import com.ancorit.core.Locator;
import com.ancorit.ocr.AzureLayout;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 纯 Java（{@link Locator}）vs FFI（{@link NativeAncorit} 调 Rust 库）的 200 字段定位性能对比。
 *
 * <p>四路对比：locateMany（批量）与 locate（逐个）× 纯 Java 与 FFI。带 JIT 预热，
 * 多轮取平均。
 *
 * <p>运行：{@code mvn -q compile} 后，用 {@code --enable-preview
 * --enable-native-access=ALL-UNNAMED} 执行本类 main。
 */
public final class LocatorPerfTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final int WARMUP_ROUNDS = 3;
  private static final int TIMED_ROUNDS = 5;

  private LocatorPerfTest() {}

  public static void main(String[] args) throws Exception {
    Path base = Path.of(args.length > 0 ? args[0] : "../anchorit-rs/tests/fixtures");
    String azure =
        Files.readString(base.resolve("media_release_2025_layout_result.json"));
    JsonNode exs =
        MAPPER.readTree(base.resolve("media_release_extractions.json").toFile()).path("extractions");
    int n = exs.size();

    String units = AzureLayout.toUnitsJson(azure);

    // 构建 locateMany 的 queries JSON。
    ArrayNode queries = MAPPER.createArrayNode();
    for (JsonNode e : exs) {
      ObjectNode q = queries.addObject();
      q.put("context", e.path("context").asText());
      q.put("value", e.path("value").asText());
      q.put("precise", true);
    }
    String queriesJson = MAPPER.writeValueAsString(queries);

    System.out.println("字段数: " + n);

    // ---- JIT / 预热 ----
    for (int i = 0; i < WARMUP_ROUNDS; i++) {
      Locator.locateMany(units, queriesJson);
      NativeAncorit.locateMany(units, queriesJson);
      for (JsonNode e : exs) {
        Locator.locate(units, e.path("context").asText(), e.path("value").asText(), true);
        NativeAncorit.locate(units, e.path("context").asText(), e.path("value").asText(), true);
      }
    }

    // ---- 计时 ----
    System.out.println("=== 批量 locateMany（1 次 / 200 字段）===");
    double javaBatch = timeBatch(() -> Locator.locateMany(units, queriesJson));
    double ffiBatch = timeBatch(() -> NativeAncorit.locateMany(units, queriesJson));

    System.out.println("=== 逐个 locate（200 次）===");
    double javaLoop = timeLoop(() -> {
      for (JsonNode e : exs) {
        Locator.locate(units, e.path("context").asText(), e.path("value").asText(), true);
      }
    });
    double ffiLoop = timeLoop(() -> {
      for (JsonNode e : exs) {
        NativeAncorit.locate(units, e.path("context").asText(), e.path("value").asText(), true);
      }
    });

    // ---- 汇总 ----
    System.out.println();
    System.out.printf(
        "批量  纯Java: %7.1f ms (%6.3f ms/字段)   FFI: %7.1f ms (%6.3f ms/字段)   Java/FFI = %.2fx%n",
        javaBatch, javaBatch / n, ffiBatch, ffiBatch / n, javaBatch / ffiBatch);
    System.out.printf(
        "逐个  纯Java: %7.1f ms (%6.3f ms/字段)   FFI: %7.1f ms (%6.3f ms/字段)   Java/FFI = %.2fx%n",
        javaLoop, javaLoop / n, ffiLoop, ffiLoop / n, javaLoop / ffiLoop);
  }

  /** 测一个批量操作（1 次调用），返回多轮平均毫秒数。 */
  private static double timeBatch(Runnable op) {
    // 丢弃首轮，取剩余轮平均。
    for (int i = 0; i < 1; i++) {
      op.run();
    }
    double sum = 0;
    for (int i = 0; i < TIMED_ROUNDS; i++) {
      long t0 = System.nanoTime();
      op.run();
      sum += (System.nanoTime() - t0) / 1e6;
    }
    return sum / TIMED_ROUNDS;
  }

  /** 测一个 200 次循环操作，返回多轮平均毫秒数。 */
  private static double timeLoop(Runnable op) {
    for (int i = 0; i < 1; i++) {
      op.run();
    }
    double sum = 0;
    for (int i = 0; i < TIMED_ROUNDS; i++) {
      long t0 = System.nanoTime();
      op.run();
      sum += (System.nanoTime() - t0) / 1e6;
    }
    return sum / TIMED_ROUNDS;
  }
}
