package com.ancorit;

import com.ancorit.core.AlignedSpan;
import com.ancorit.core.AlignmentEngine;
import com.ancorit.core.Annotator;
import com.ancorit.core.Location;
import com.ancorit.core.Locator;
import com.ancorit.core.Resolver;
import com.ancorit.core.TextUnit;
import java.util.List;

/**
 * One-call facade over the anchoring pipeline, mirroring anchorite's
 * "align + annotate" workflow.
 */
public final class Ancorit {

  private Ancorit() {}

  /** Align source units onto the derived text and inject {@code data-location} spans. */
  public static String annotate(String derivedText, List<TextUnit> units) {
    return annotate(derivedText, units, 0.5, 0.9);
  }

  public static String annotate(
      String derivedText, List<TextUnit> units, double uniquenessThreshold, double minOverlap) {
    List<AlignedSpan> spans = AlignmentEngine.align(derivedText, units, uniquenessThreshold, minOverlap);
    return Annotator.annotate(derivedText, spans);
  }

  /** Align only, returning the spans (without injecting them). */
  public static List<AlignedSpan> align(String derivedText, List<TextUnit> units) {
    return AlignmentEngine.align(derivedText, units, 0.5, 0.9);
  }

  /** Resolve a quote to the source locations it covers (align + annotate + resolve). */
  public static List<Location> resolve(String derivedText, List<TextUnit> units, String quote) {
    String annotated = annotate(derivedText, units);
    return Resolver.resolve(annotated, List.of(quote)).getOrDefault(quote, List.of());
  }

  // ---------------------------------------------------------------------
  // Pure-Java JSON façade (no native library), mirroring NativeAncorit.
  // ---------------------------------------------------------------------

  /** Pure-Java annotate from units JSON; returns the annotated Markdown (not JSON-encoded). */
  public static String annotateFromJson(String derivedText, String unitsJson) {
    return annotate(derivedText, Locator.parseUnits(unitsJson));
  }

  /** Pure-Java locate: same JSON response shape as {@link Locator#locate}. */
  public static String locate(String unitsJson, String context) {
    return Locator.locate(unitsJson, context, "", false);
  }

  public static String locate(String unitsJson, String context, String value) {
    return Locator.locate(unitsJson, context, value, true);
  }

  public static String locate(String unitsJson, String context, String value, boolean precise) {
    return Locator.locate(unitsJson, context, value, precise);
  }

  public static String locate(
      String unitsJson, String context, String value, boolean precise, boolean fallbackToContext) {
    return Locator.locate(unitsJson, context, value, precise, fallbackToContext);
  }

  public static String locate(
      String unitsJson, String context, String value, boolean precise, double valueCoverage) {
    return Locator.locate(unitsJson, context, value, precise, valueCoverage);
  }

  public static String locate(
      String unitsJson,
      String context,
      String value,
      boolean precise,
      double valueCoverage,
      boolean fallbackToContext) {
    return Locator.locate(unitsJson, context, value, precise, valueCoverage, fallbackToContext);
  }

  /** Pure-Java batch locate: same JSON response shape as {@link Locator#locateMany}. */
  public static String locateMany(String unitsJson, String queriesJson) {
    return Locator.locateMany(unitsJson, queriesJson);
  }
}
