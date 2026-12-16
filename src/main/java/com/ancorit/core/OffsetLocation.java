package com.ancorit.core;

/**
 * A UTF-8 byte-offset range in a plain-text source.
 *
 * @param start inclusive start byte offset
 * @param end   exclusive end byte offset
 */
public record OffsetLocation(long start, long end) implements Location {
  @Override
  public String kind() {
    return "offset";
  }
}
