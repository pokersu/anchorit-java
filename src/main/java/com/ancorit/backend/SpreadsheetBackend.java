package com.ancorit.backend;

import com.ancorit.core.CellLocation;
import com.ancorit.core.TextNormalizer;
import com.ancorit.core.TextUnit;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Spreadsheet backend: turns cell records into {@link TextUnit}s carrying
 * {@link CellLocation}s.
 *
 * <p>Input shape: {@code [{"sheet", "row", "col", "text", ("endRow", "endCol")}, ...]}
 * with 0-indexed rows/cols. Cells are ordered sheet → row → col (reading order)
 * and assigned sequential {@code sourceIndex} values.
 */
public final class SpreadsheetBackend {

  private SpreadsheetBackend() {}

  private record Cell(String sheet, int row, int col, int endRow, int endCol, String text) {}

  public static List<TextUnit> fromCells(String json) throws IOException {
    JsonNode root = BackendJson.readRoot(json);
    List<Cell> cells = new ArrayList<>();
    if (root != null && root.isArray()) {
      for (JsonNode item : root) {
        String text = BackendJson.str(item, "text", "");
        if (text.isEmpty()) {
          continue;
        }
        String sheet = BackendJson.str(item, "sheet", "Sheet1");
        int row = BackendJson.asI32(BackendJson.i64Or(item, "row", 0L));
        int col = BackendJson.asI32(BackendJson.i64Or(item, "col", 0L));
        Long endRowValue = BackendJson.i64Field(item, "endRow");
        int endRow = endRowValue != null ? BackendJson.asI32(endRowValue) : row + 1;
        Long endColValue = BackendJson.i64Field(item, "endCol");
        int endCol = endColValue != null ? BackendJson.asI32(endColValue) : col + 1;
        cells.add(new Cell(sheet, row, col, endRow, endCol, text));
      }
    }

    cells.sort(
        Comparator.comparing(Cell::sheet, TextNormalizer::rustStringCompare)
            .thenComparingInt(Cell::row)
            .thenComparingInt(Cell::col));

    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    for (Cell c : cells) {
      units.add(
          new TextUnit(
              c.text(), new CellLocation(c.sheet(), c.row(), c.col(), c.endRow(), c.endCol()), order++));
    }
    return units;
  }
}
