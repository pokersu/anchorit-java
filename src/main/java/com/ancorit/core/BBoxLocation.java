package com.ancorit.core;

/**
 * A visual bounding box on a page, mirroring anchorite's coordinate convention:
 * {@code (top, left, bottom, right)} in 0–1000 normalized page space.
 */
public record BBoxLocation(int top, int left, int bottom, int right) implements Location {
  @Override
  public String kind() {
    return "bbox";
  }
}
