package com.ancorit.core;

/**
 * Tunables for {@link AlignmentEngine}.
 *
 * @param minOverlap          minimum fraction of a unit's normalized length that must
 *                            match exactly for it to be accepted (anchorite: 0.9)
 * @param uniquenessThreshold an anchor is accepted only when its best-match score exceeds
 *                            this fraction of its second-best score (anchorite: 0.5)
 * @param newCoverage         minimum fraction of a proposed span that must be new
 *                            (not already claimed by a higher-scoring unit)
 * @param enforceOrder        when true, units with a {@code sourceIndex >= 0} must map
 *                            in increasing source order (anchorite's page consistency)
 */
public record AlignOptions(
    double minOverlap, double uniquenessThreshold, double newCoverage, boolean enforceOrder) {

  public static AlignOptions defaults() {
    return new AlignOptions(0.9, 0.5, 0.9, true);
  }
}
