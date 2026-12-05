package com.ancorit;

import com.ancorit.core.AlignOptions;
import com.ancorit.core.AlignedSpan;
import com.ancorit.core.AlignmentEngine;
import com.ancorit.core.Annotator;
import com.ancorit.core.Location;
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
    return annotate(derivedText, units, AlignOptions.defaults());
  }

  public static String annotate(String derivedText, List<TextUnit> units, AlignOptions options) {
    List<AlignedSpan> spans = AlignmentEngine.align(derivedText, units, options);
    return Annotator.annotate(derivedText, spans);
  }

  /** Align only, returning the spans (without injecting them). */
  public static List<AlignedSpan> align(String derivedText, List<TextUnit> units) {
    return AlignmentEngine.align(derivedText, units, AlignOptions.defaults());
  }

  /** Resolve a quote to the source locations it covers (align + annotate + resolve). */
  public static List<Location> resolve(String derivedText, List<TextUnit> units, String quote) {
    String annotated = annotate(derivedText, units);
    return Resolver.resolve(annotated, List.of(quote)).getOrDefault(quote, List.of());
  }
}
