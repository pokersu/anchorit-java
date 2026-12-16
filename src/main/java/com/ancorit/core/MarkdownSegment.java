package com.ancorit.core;

/**
 * One fine-grained semantic unit from Markdown — the 1:1 counterpart of
 * anchorite's {@code MarkdownSegment}.
 *
 * @param text    segment text (Markdown syntax preserved, HTML comments stripped)
 * @param page    page index inferred from {@code <!--page-->} markers, or null
 * @param mdStart UTF-8 byte offset of the enclosing block in the normalized Markdown
 * @param mdEnd   UTF-8 byte offset of the end of the enclosing block
 */
public record MarkdownSegment(String text, Integer page, long mdStart, long mdEnd) {}
