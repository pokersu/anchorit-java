package com.ancorit.core;

/** A half-open {@code [start, end)} UTF-8 byte range. */
public record Span(long start, long end) implements Comparable<Span> {

  public long len() {
    return end - start;
  }

  /** Mirrors Rust {@code Span::is_empty}: {@code end <= start}. */
  public boolean isEmpty() {
    return end <= start;
  }

  @Override
  public int compareTo(Span other) {
    int c = Long.compare(start, other.start);
    return c != 0 ? c : Long.compare(end, other.end);
  }
}
