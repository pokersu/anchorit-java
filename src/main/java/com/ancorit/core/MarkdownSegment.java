package com.ancorit.core;

/**
 * One fine-grained semantic unit from Markdown — the 1:1 counterpart of
 * anchorite's {@code MarkdownSegment}.
 *
 * @param text    segment text (Markdown syntax preserved, HTML comments stripped)
 * @param page    page index inferred from {@code <!--page-->} markers, or null
 * @param mdStart start offset of the enclosing block in the original Markdown
 * @param mdEnd   end offset of the enclosing block in the original Markdown
 */
public record MarkdownSegment(String text, Integer page, int mdStart, int mdEnd) {}
