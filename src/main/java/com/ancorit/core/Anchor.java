package com.ancorit.core;

import java.util.List;

/**
 * A text fragment linked to a page region — the 1:1 counterpart of Rust
 * {@code Anchor}. {@code boxes} holds the locations associated with the
 * fragment.
 */
public record Anchor(String text, int page, List<Location> boxes) {}
