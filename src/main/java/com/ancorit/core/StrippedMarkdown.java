package com.ancorit.core;

import java.util.List;

/**
 * Markdown with annotation tags stripped, plus a validation map — the 1:1
 * counterpart of anchorite's {@code StrippedMarkdown}.
 *
 * @param plainText     the Markdown with all {@code <span>} tags removed
 * @param validationMap sorted list of {@code (start, end, anchor)} ranges in plain-text
 */
public record StrippedMarkdown(String plainText, List<ValidationSpan> validationMap) {}
