package com.ancorit.core;

/**
 * Compact {@code kind:value} serialization for {@link Location}s, used inside
 * {@code data-location} attributes.
 */
public final class Locations {

  private Locations() {}

  public static String encode(Location loc) {
    return switch (loc) {
      case TimeLocation t -> "time:" + t.startMs() + "," + t.endMs();
      case BBoxLocation b -> "bbox:" + b.top() + "," + b.left() + "," + b.bottom() + "," + b.right();
      case CellLocation c ->
          "cell:" + c.sheet() + ":" + c.row() + ":" + c.col() + ":" + c.endRow() + ":" + c.endCol();
      case SelectorLocation s -> "selector:" + s.selector();
      case OffsetLocation o -> "offset:" + o.start() + "," + o.end();
    };
  }

  /**
   * Parse a compact location string produced by {@link #encode}, mirroring
   * Rust {@code annotate::parse_location}. Throws {@link IllegalArgumentException}
   * on malformed input (Rust panics).
   */
  public static Location parse(String s) {
    int colon = s.indexOf(':');
    if (colon < 0) {
      throw new IllegalArgumentException("invalid data-location: " + s);
    }
    String kind = s.substring(0, colon);
    String value = s.substring(colon + 1);
    return switch (kind) {
      case "time" -> {
        String[] p = value.split(",", -1);
        yield new TimeLocation(Long.parseLong(p[0]), Long.parseLong(p[1]));
      }
      case "bbox" -> {
        String[] p = value.split(",", -1);
        yield new BBoxLocation(
            Integer.parseInt(p[0]), Integer.parseInt(p[1]),
            Integer.parseInt(p[2]), Integer.parseInt(p[3]));
      }
      case "cell" -> {
        String[] p = value.split(":", -1);
        yield new CellLocation(
            p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]),
            Integer.parseInt(p[3]), Integer.parseInt(p[4]));
      }
      case "selector" -> new SelectorLocation(value);
      case "offset" -> {
        String[] p = value.split(",", -1);
        yield new OffsetLocation(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
      }
      default -> throw new IllegalArgumentException("unknown location kind: " + kind);
    };
  }
}
