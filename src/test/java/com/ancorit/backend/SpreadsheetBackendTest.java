package com.ancorit.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ancorit.core.CellLocation;
import com.ancorit.core.TextUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

class SpreadsheetBackendTest {

  @Test
  void fromCellsOrdersRowThenColumn() throws Exception {
    String json = """
        [{"sheet": "Sheet1", "row": 1, "col": 0, "text": "b1"},
         {"sheet": "Sheet1", "row": 0, "col": 1, "text": "a2"},
         {"sheet": "Sheet1", "row": 0, "col": 0, "text": "a1"}]
        """;
    List<TextUnit> units = SpreadsheetBackend.fromCells(json);
    assertEquals(3, units.size());
    assertEquals("a1", units.get(0).text());
    assertEquals("a2", units.get(1).text());
    assertEquals("b1", units.get(2).text());
    assertEquals(0, units.get(0).sourceIndex());
    assertEquals(new CellLocation("Sheet1", 0, 0, 1, 1), units.get(0).location());
  }

  @Test
  void mergedRangeUsesEndRowEndCol() throws Exception {
    String json = """
        [{"sheet": "S", "row": 0, "col": 0, "endRow": 2, "endCol": 3, "text": "merged"}]
        """;
    List<TextUnit> units = SpreadsheetBackend.fromCells(json);
    assertEquals(new CellLocation("S", 0, 0, 2, 3), units.get(0).location());
  }

  @Test
  void skipsBlankCells() throws Exception {
    String json = """
        [{"sheet": "S", "row": 0, "col": 0, "text": ""},
         {"sheet": "S", "row": 0, "col": 1, "text": "kept"}]
        """;
    List<TextUnit> units = SpreadsheetBackend.fromCells(json);
    assertEquals(1, units.size());
    assertEquals("kept", units.get(0).text());
  }
}
