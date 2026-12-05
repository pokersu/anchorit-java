package com.ancorit.core;

/**
 * One entry of {@link StrippedMarkdown#validationMap}: an anchor's character
 * range in the stripped plain text, paired with the location it resolves to.
 */
public record ValidationSpan(int start, int end, Location location) {}
