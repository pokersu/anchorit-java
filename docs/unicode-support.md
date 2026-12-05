# Unicode (multi-language) alignment — dual-path strategy

The Java port mirrors the Rust port's dual-path Unicode support:

- **ASCII-only sequences** keep the dense byte matrix (`SeqSmith` over
  `ALIGN_ALPHABET_STRICT`), preserving the 1:1 behavior and golden tests.
- **Any non-ASCII sequence** switches to Unicode code points with rule scoring
  (identical = +1, distinct = -1).

## Changes

- `TextNormalizer`: `nfkd_alnum`/`strict`/`loose` preserve Unicode letters and
  digits via `Character.isLetterOrDigit`; ASCII folding uses an ASCII-only
  lowercaser (mirrors the Rust port's `to_ascii_lowercase`).
- `NormalizedText`: now stores `int[] codepoints` (was `byte[]`), with
  `isAsciiOnly()` and `bytes()` for the ASCII fast path.
- `SeqSmith`: added `alignInt`/`computeStatsInt` (rule-scored Gotoh core) and
  `local/global/localGlobal/overlapAlignUnicode`, `localAlignUnicodeMasked`,
  `topKUngappedLocalAlignUnicode`, plus `*ManyUnicode` batch variants.
- `AlignmentEngine`: fragments store `int[]` code points; `alignLocalGlobalMany`
  / `alignTopKMany` dispatch on ASCII-ness.
- `Resolver`: `RSeq` abstraction (ASCII bytes vs Unicode code points) with
  masked-scoring sentinel `Integer.MAX_VALUE`.

## Build

JDK 21 requires `--enable-preview` for the FFM binding; the pom now sets it on
both compiler and surefire:

```bash
JAVA_HOME="$(/usr/libexec/java_home -v 21)" mvn test
```

## Tests

163 tests pass, including new CJK normalization/alignment/quote tests.
