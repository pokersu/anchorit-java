package com.ancorit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.core.AlignOptions;
import com.ancorit.core.AlignedSpan;
import com.ancorit.core.AlignmentEngine;
import com.ancorit.core.Annotator;
import com.ancorit.core.Location;
import com.ancorit.core.Resolver;
import com.ancorit.core.TextUnit;
import com.ancorit.core.TimeLocation;
import java.util.List;
import org.junit.jupiter.api.Test;

class AncoritEndToEndTest {

  @Test
  void audioAnchoringEndToEnd() {
    List<TextUnit> units =
        List.of(
            new TextUnit("welcome to the meeting", new TimeLocation(0, 2500), 0),
            new TextUnit("today we discuss the roadmap", new TimeLocation(2500, 5000), 1));

    // LLM-normalized text (added punctuation, preserved the two sentences).
    String derived = "Welcome to the meeting. Today we discuss the roadmap.";

    List<AlignedSpan> spans = AlignmentEngine.align(derived, units, AlignOptions.defaults());
    assertEquals(2, spans.size());
    assertEquals(new TimeLocation(0, 2500), spans.get(0).location());
    assertEquals(new TimeLocation(2500, 5000), spans.get(1).location());

    String annotated = Annotator.annotate(derived, spans);
    assertTrue(annotated.contains("data-location=\"time:0,2500\""));
    assertTrue(annotated.contains("data-location=\"time:2500,5000\""));
  }

  @Test
  void resolveQuoteBackToTimeRange() {
    List<TextUnit> units =
        List.of(
            new TextUnit("welcome to the meeting", new TimeLocation(0, 2500), 0),
            new TextUnit("today we discuss the roadmap", new TimeLocation(2500, 5000), 1));
    String derived = "Welcome to the meeting. Today we discuss the roadmap.";

    List<Location> locs = Ancorit.resolve(derived, units, "we discuss the roadmap");
    assertEquals(List.of(new TimeLocation(2500, 5000)), locs);
  }

  @Test
  void facadeAnnotateMatchesManualPipeline() {
    List<TextUnit> units =
        List.of(new TextUnit("hello world", new TimeLocation(1000, 2000), 0));
    String derived = "Hello world!";
    String annotated = Ancorit.annotate(derived, units);
    assertTrue(annotated.contains("data-location=\"time:1000,2000\""));
  }
}
