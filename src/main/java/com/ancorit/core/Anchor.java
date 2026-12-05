package com.ancorit.core;

import java.util.List;

/**
 * A text fragment linked to a page region — the 1:1 counterpart of anchorite's
 * {@code Anchor}. {@code boxes} holds one bounding box per visual line covered
 * by the fragment (typically one).
 */
public record Anchor(String text, int page, List<BBoxLocation> boxes) {

  public Anchor(String text, int page, BBoxLocation box) {
    this(text, page, List.of(box));
  }

  /** Convert to the generalized {@link TextUnit} used by the alignment core. */
  public TextUnit toTextUnit() {
    return new TextUnit(text, boxes.get(0), page);
  }
}
