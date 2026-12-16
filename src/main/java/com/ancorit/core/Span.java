package com.ancorit.core;

/** A half-open {@code [start, end)} interval over character/byte offsets. */
public record Span(int start, int end) {

  public int length() {
    return end - start;
  }

  /** Alias matching Rust {@code Span::len}. */
  public int len() {
    return length();
  }

  /** Mirrors Rust {@code Span::is_empty}: {@code end <= start}. */
  public boolean isEmpty() {
    return end <= start;
  }
}
