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
}
