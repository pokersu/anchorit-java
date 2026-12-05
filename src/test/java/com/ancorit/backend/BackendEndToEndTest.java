package com.ancorit.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.Ancorit;
import com.ancorit.core.Location;
import com.ancorit.core.TextUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

/** End-to-end: backend JSON -> align -> annotated Markdown -> resolve. */
class BackendEndToEndTest {

  @Test
  void pdfBackendEndToEnd() throws Exception {
    String ocrJson =
        """
        [{"text": "observations of a nebula", "page": 0, "rect": [52, 120, 68, 880]},
         {"text": "edwin hubble", "page": 0, "rect": [80, 340, 92, 660]}]
        """;
    List<TextUnit> units = VisualBackend.fromRects(ocrJson);
    String markdown = "# Observations of a Nebula\n\n*Edwin Hubble*, 1929";

    String anchored = Ancorit.annotate(markdown, units);
    assertTrue(anchored.contains("data-location=\"bbox:52,120,68,880\""));
    assertTrue(anchored.contains("data-location=\"bbox:80,340,92,660\""));

    List<Location> locs = Ancorit.resolve(markdown, units, "Observations of a Nebula");
    assertEquals(1, locs.size());
  }

  @Test
  void spreadsheetBackendEndToEnd() throws Exception {
    String cellsJson =
        """
        [{"sheet": "S", "row": 0, "col": 0, "text": "revenue"},
         {"sheet": "S", "row": 1, "col": 0, "text": "q3 revenue grew"}]
        """;
    List<TextUnit> units = SpreadsheetBackend.fromCells(cellsJson);
    String markdown = "Revenue\n\nQ3 revenue grew.";

    String anchored = Ancorit.annotate(markdown, units);
    assertTrue(anchored.contains("data-location=\"cell:S:0:0:1:1\""));
    assertTrue(anchored.contains("data-location=\"cell:S:1:0:2:1\""));
  }

  @Test
  void htmlBackendEndToEnd() {
    String html = "<h1>Introduction</h1><p>This is the intro.</p>";
    List<TextUnit> units = TreeBackend.fromHtml(html);
    String markdown = "# Introduction\n\nThis is the intro.";

    String anchored = Ancorit.annotate(markdown, units);
    assertTrue(anchored.contains("data-location=\"selector:"));
  }
}
