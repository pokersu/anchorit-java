package com.ancorit.core;

/**
 * A character-offset range in a plain-text source.
 *
 * @param start inclusive start offset
 * @param end   exclusive end offset
 */
public record OffsetLocation(int start, int end) implements Location {
  @Override
  public String kind() {
    return "offset";
  }
}
