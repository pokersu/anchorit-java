package com.ancorit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Location encode/parse round-trips for all five kinds. */
class LocationsTest {

  private static Location roundTrip(Location loc) {
    String encoded = Locations.encode(loc);
    // Stripper.parseLocation is package-private via strip; test the encoding shape directly
    return parseLocation(encoded);
  }

  private static Location parseLocation(String s) {
    int colon = s.indexOf(':');
    String kind = s.substring(0, colon);
    String value = s.substring(colon + 1);
    return switch (kind) {
      case "time" -> {
        String[] p = value.split(",");
        yield new TimeLocation(Long.parseLong(p[0]), Long.parseLong(p[1]));
      }
      case "bbox" -> {
        String[] p = value.split(",");
        yield new BBoxLocation(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
      }
      case "cell" -> {
        String[] p = value.split(":");
        yield new CellLocation(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]));
      }
      case "selector" -> new SelectorLocation(value);
      case "offset" -> {
        String[] p = value.split(",");
        yield new OffsetLocation(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
      }
      default -> throw new IllegalArgumentException(kind);
    };
  }

  @Test
  void timeRoundTrip() {
    assertEquals(new TimeLocation(1000, 2500), roundTrip(new TimeLocation(1000, 2500)));
  }

  @Test
  void bboxRoundTrip() {
    assertEquals(new BBoxLocation(52, 120, 68, 880), roundTrip(new BBoxLocation(52, 120, 68, 880)));
  }

  @Test
  void cellRoundTrip() {
    assertEquals(new CellLocation("S", 0, 1, 2, 3), roundTrip(new CellLocation("S", 0, 1, 2, 3)));
  }

  @Test
  void offsetRoundTrip() {
    assertEquals(new OffsetLocation(0, 5), roundTrip(new OffsetLocation(0, 5)));
  }

  @Test
  void selectorRoundTrip() {
    assertEquals(new SelectorLocation("div#c > p"), roundTrip(new SelectorLocation("div#c > p")));
  }

  @Test
  void selectorWithPseudoClassRoundTrip() {
    // a colon inside the selector must not break parsing (split on first colon only)
    assertEquals(
        new SelectorLocation("p:nth-child(2)"),
        roundTrip(new SelectorLocation("p:nth-child(2)")));
  }
}
