package com.ancorit.core;

/**
 * A generalized position inside a source document.
 *
 * <p>This is the Java counterpart of anchorite's {@code BBox}, generalized so one
 * alignment core can serve every backend:
 *
 * <ul>
 *   <li>{@link TimeLocation} — audio/STT time range
 *   <li>{@link BBoxLocation} — PDF/image visual bounding box
 *   <li>{@link CellLocation} — spreadsheet cell / range
 *   <li>{@link SelectorLocation} — HTML/DOM element selector
 * </ul>
 */
public sealed interface Location
    permits TimeLocation, BBoxLocation, CellLocation, SelectorLocation, OffsetLocation {

  /** Stable kind tag used when serializing a location (e.g. {@code data-location}). */
  String kind();
}
