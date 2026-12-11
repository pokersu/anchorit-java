package com.ancorit.nativeffi;

import com.ancorit.core.Locator;
import com.ancorit.ocr.AzureLayout;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 纯 Java vs FFI 的 CPU / 内存资源基准（批量 locateMany，200 字段）。
 *
 * <p>进程内测量：wall time、线程 CPU 时间（{@link ThreadMXBean}）、Java 堆峰值。
 * 进程级内存（含 Rust native 堆）用 {@code /usr/bin/time -l} 从外部测峰值 RSS。
 *
 * <p>用法：{@code LocatorResourcePerfTest <java|ffi>}，配合
 * {@code /usr/bin/time -l java --enable-preview --enable-native-access=ALL-UNNAMED ...}。
 */
public final class LocatorResourcePerfTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final int WARMUP_ROUNDS = 3;
  private static final int TIMED_ROUNDS = 10;

  private LocatorResourcePerfTest() {}

  public static void main(String[] args) throws Exception {
    String mode = args.length > 0 ? args[0] : "java";
    boolean java = "java".equals(mode);

    Path base = Path.of("../anchorit-rs/tests/fixtures");
    String azure = Files.readString(base.resolve("media_release_2025_layout_result.json"));
    JsonNode exs =
        MAPPER.readTree(base.resolve("media_release_extractions.json").toFile()).path("extractions");
    int n = exs.size();

    String units = AzureLayout.toUnitsJson(azure);
    ArrayNode queries = MAPPER.createArrayNode();
    for (JsonNode e : exs) {
      ObjectNode q = queries.addObject();
      q.put("context", e.path("context").asText());
      q.put("value", e.path("value").asText());
      q.put("precise", true);
    }
    String queriesJson = MAPPER.writeValueAsString(queries);

    // 预热
    for (int i = 0; i < WARMUP_ROUNDS; i++) {
      if (java) {
        Locator.locateMany(units, queriesJson);
      } else {
        NativeAncorit.locateMany(units, queriesJson);
      }
    }

    ThreadMXBean tmx = ManagementFactory.getThreadMXBean();
    long peakHeap = 0;

    // 计时 + 采样堆峰值
    long wallStart = System.nanoTime();
    long cpuStart = tmx.getCurrentThreadCpuTime();
    for (int i = 0; i < TIMED_ROUNDS; i++) {
      if (java) {
        Locator.locateMany(units, queriesJson);
      } else {
        NativeAncorit.locateMany(units, queriesJson);
      }
      long used = usedHeap();
      if (used > peakHeap) {
        peakHeap = used;
      }
    }
    long cpuEnd = tmx.getCurrentThreadCpuTime();
    long wallEnd = System.nanoTime();

    double wallMs = (wallEnd - wallStart) / 1e6 / TIMED_ROUNDS;
    double cpuMs = (cpuEnd - cpuStart) / 1e6 / TIMED_ROUNDS;

    System.out.printf(
        "mode=%s  rounds=%d  wall=%.1f ms/轮  cpu=%.1f ms/轮  cpu/wall=%.2f  peakHeap=%.1f MB%n",
        java ? "java" : "ffi",
        TIMED_ROUNDS,
        wallMs,
        cpuMs,
        cpuMs / wallMs,
        peakHeap / 1024.0 / 1024.0);
  }

  private static long usedHeap() {
    Runtime rt = Runtime.getRuntime();
    return rt.totalMemory() - rt.freeMemory();
  }
}
