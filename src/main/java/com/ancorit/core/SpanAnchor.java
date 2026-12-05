package com.ancorit.core;

/**
 * A bounding box paired with its character range in the source Markdown — the
 * 1:1 counterpart of anchorite's {@code SpanAnchor}.
 */
public record SpanAnchor(Span span, int page, BBoxLocation box) {}
