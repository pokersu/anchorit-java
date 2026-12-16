package com.ancorit.core;

/**
 * A text fragment extracted from a source, paired with the location it came from.
 *
 * @param text        the exact text of the unit as it appears in the source
 * @param location    where in the source this unit lives
 * @param sourceIndex a backend-specific stable ordering key (e.g. reading order), used
 *                    for ordering constraints; -1 means "no explicit order"
 */
public record TextUnit(String text, Location location, int sourceIndex) {}
