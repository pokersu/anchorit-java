package com.ancorit.nativeffi;

import com.ancorit.Ancorit;
import com.ancorit.backend.VisualBackend;
import com.ancorit.core.TextUnit;
import java.util.List;

/**
 * End-to-end test: call the Rust core (via FFM) with STT time-series data and
 * print the anchored Markdown.
 */
public final class FfmDemo {

  private FfmDemo() {}

  public static void main(String[] args) {
    String markdown =
        "Welcome, everyone, to the quarterly review. We shipped the new dashboard last week. Next quarter, we focus on mobile.";

    String unitsJson =
        """
        [
          {"text": "welcome everyone to the quarterly review", "kind": "time", "start_ms": 0, "end_ms": 3200, "source_index": 0},
          {"text": "we shipped the new dashboard last week", "kind": "time", "start_ms": 3200, "end_ms": 6500, "source_index": 1},
          {"text": "next quarter we focus on mobile", "kind": "time", "start_ms": 6500, "end_ms": 9000, "source_index": 2}
        ]""";

    String anchored = NativeAncorit.annotate(markdown, unitsJson);
    System.out.println("=== Rust core via FFM ===");
    System.out.println(anchored);

    // VisualBackend (Java-side OCR adapter) -> pure-Java alignment core
    String ocrJson =
        """
        [
          {"text": "observations of a nebula", "page": 0, "rect": [52, 120, 68, 880]},
          {"text": "edwin hubble", "page": 0, "rect": [80, 340, 92, 660]}
        ]""";
    System.out.println("\n=== VisualBackend (OCR bbox) ===");
    try {
      List<TextUnit> units = VisualBackend.fromRects(ocrJson);
      System.out.println(
          Ancorit.annotate("# Observations of a Nebula\n\n*Edwin Hubble*, 1929", units));
    } catch (java.io.IOException e) {
      throw new RuntimeException(e);
    }
  }
}
