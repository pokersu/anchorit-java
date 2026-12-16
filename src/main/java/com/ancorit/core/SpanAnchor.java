package com.ancorit.core;

/**
 * A location paired with its UTF-8 byte range in the source Markdown — the
 * 1:1 counterpart of Rust {@code SpanAnchor}.
 */
public record SpanAnchor(Span span, int page, Location box_) {}
