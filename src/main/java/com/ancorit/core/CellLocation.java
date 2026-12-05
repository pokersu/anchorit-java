package com.ancorit.core;

/**
 * A spreadsheet cell, identified by sheet name and 0-indexed row/column.
 * A single cell is {@code (row, col) == (endRow - 1, endCol - 1)}; multi-cell
 * ranges use the half-open {@code [row, endRow) x [col, endCol)} form.
 */
public record CellLocation(
    String sheet, int row, int col, int endRow, int endCol) implements Location {
  @Override
  public String kind() {
    return "cell";
  }
}
