package com.ancorit.core.alignment;

/**
 * The kind of a contiguous run inside an alignment.
 *
 * <p>Names match seq-smith's {@code FragmentType} exactly:
 * {@code AGap} is a gap in A (consumes only B/query), {@code BGap} is a gap in
 * B (consumes only A/reference), {@code Match} consumes one of each.
 */
public enum FragmentType {
  /** Characters present only in B (a gap in A, i.e. insertion in the query). */
  AGap,
  /** Characters present only in A (a gap in B, i.e. deletion in the query). */
  BGap,
  /** One-to-one character correspondence between the two sequences. */
  Match
}
