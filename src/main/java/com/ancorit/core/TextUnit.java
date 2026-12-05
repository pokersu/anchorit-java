package com.ancorit.core;

/**
 * A text fragment extracted from a source, paired with the location it came from.
 *
 * <p>This is the generalized analogue of anchorite's {@code Anchor(text, page, boxes)}:
 * a backend extracts {@code TextUnit}s from its source (STT words, OCR lines, cells,
 * DOM text nodes), and the alignment core maps derived text back onto them.
 *
 * @param text       the exact text of the unit as it appears in the source
 * @param location   where in the source this unit lives
 * @param sourceIndex a backend-specific stable ordering key (e.g. reading order), used
 *                    for ordering constraints; -1 means "no explicit order"
 */
public record TextUnit(String text, Location location, int sourceIndex) {

  public TextUnit(String text, Location location) {
    this(text, location, -1);
  }
}
