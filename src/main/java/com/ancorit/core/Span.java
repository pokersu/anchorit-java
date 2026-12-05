package com.ancorit.core;

/** A half-open {@code [start, end)} interval over character/byte offsets. */
public record Span(int start, int end) {

  public int length() {
    return end - start;
  }
}
