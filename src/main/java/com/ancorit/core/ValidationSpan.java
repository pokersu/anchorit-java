package com.ancorit.core;

/**
 * One entry of {@link StrippedMarkdown#validationMap}: an anchor's UTF-8 byte
 * range in the stripped plain text, paired with the location it resolves to.
 */
public record ValidationSpan(long start, long end, Location location) {}
