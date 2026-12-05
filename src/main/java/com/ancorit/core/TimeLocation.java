package com.ancorit.core;

/**
 * A time range in an audio/video source (STT), in milliseconds.
 *
 * @param startMs inclusive start timestamp
 * @param endMs   exclusive end timestamp
 */
public record TimeLocation(long startMs, long endMs) implements Location {
  @Override
  public String kind() {
    return "time";
  }
}
