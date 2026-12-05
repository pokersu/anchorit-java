package com.ancorit.core.alignment;

/**
 * A contiguous run within an alignment.
 *
 * @param type   {@link FragmentType}
 * @param aStart start offset in sequence A (reference)
 * @param bStart start offset in sequence B (query)
 * @param len    number of characters consumed
 */
public record Fragment(FragmentType type, int aStart, int bStart, int len) {}
