package com.ancorit.backend;

import com.ancorit.core.CellLocation;
import com.ancorit.core.TextUnit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private SpreadsheetBackend() {}

  private record Cell(String sheet, int row, int col, int endRow, int endCol, String text) {}

  public static List<TextUnit> fromCells(String json) throws IOException {
    JsonNode root = MAPPER.readTree(json);
    List<Cell> cells = new ArrayList<>();
    for (JsonNode item : root) {
      String text = item.path("text").asText();
      if (text == null || text.isBlank()) {
        continue;
      }
      String sheet = item.path("sheet").asText("Sheet1");
      int row = item.path("row").asInt();
      int col = item.path("col").asInt();
      int endRow = item.has("endRow") ? item.path("endRow").asInt() : row + 1;
      int endCol = item.has("endCol") ? item.path("endCol").asInt() : col + 1;
      cells.add(new Cell(sheet, row, col, endRow, endCol, text));
    }

    cells.sort(
        Comparator.comparing(Cell::sheet)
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
