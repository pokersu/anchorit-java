package com.ancorit;

import com.ancorit.backend.TimeSeriesBackend;
import com.ancorit.core.AlignedSpan;
import com.ancorit.core.Location;
import com.ancorit.core.TextUnit;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * End-to-end demo: Whisper-style STT JSON + LLM-normalized text
 * -> time-anchored text -> resolve a quote back to a time range.
 *
 * Run: mvn -q compile org.codehaus.mojo:exec-maven-plugin:3.5.0:java -Dexec.mainClass=com.ancorit.Demo
 */
public final class Demo {

  private Demo() {}

  public static void main(String[] args) throws Exception {
    String whisperJson =
        """
        {"segments": [
          {"text": "welcome everyone to the quarterly review", "start": 0.0, "end": 3.2},
          {"text": "we shipped the new dashboard last week", "start": 3.2, "end": 6.5},
          {"text": "next quarter we focus on mobile", "start": 6.5, "end": 9.0}
        ]}
        """;

    // The LLM normalized the transcript: punctuation added, wording kept.
    String derived =
        "Welcome, everyone, to the quarterly review. We shipped the new dashboard last week. Next quarter, we focus on mobile.";

    List<TextUnit> units = TimeSeriesBackend.fromWhisper(whisperJson);

    String annotated = Ancorit.annotate(derived, units);
    System.out.println("=== time-anchored text ===");
    System.out.println(annotated);
    System.out.println();

    List<AlignedSpan> spans = Ancorit.align(derived, units);
    System.out.println("=== aligned spans ===");
    byte[] derivedBytes = derived.getBytes(StandardCharsets.UTF_8);
    for (AlignedSpan s : spans) {
      String slice =
          new String(
              derivedBytes,
              (int) s.start(),
              (int) (s.end() - s.start()),
              StandardCharsets.UTF_8);
      System.out.printf(
          "  [%s] %s -> %s%n", s.unit().location(), slice, s.unit().text());
    }
    System.out.println();

    System.out.println("=== resolve quotes ===");
    // Note: quotes shorter than ~15 matched chars are rejected by MIN_SCORE,
    // mirroring anchorite's anti-false-match threshold.
    for (String quote : List.of("the new dashboard last week", "focus on mobile", "quarterly review")) {
      List<Location> locs = Ancorit.resolve(derived, units, quote);
      System.out.printf("  \"%s\" -> %s%n", quote, locs);
    }
  }
}
