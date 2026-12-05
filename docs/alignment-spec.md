# anchorite ↔ ancorit-java 方法级对齐规格（1:1）

本文档是"完全 1:1 复刻 anchorite（含底层 seq-smith）"的完整方法级清单。
状态：`✓` 已对齐 / `△` 部分对齐（需补）/ `✗` 未实现。

> 命名约定：seq-smith 的 `FragmentType.AGap` = gap in A（只消耗 query b）↔
> Java 现有的 `B_GAP`；`BGap` ↔ `A_GAP`。**最终命名将与 seq-smith 完全一致**
> （`AGap`/`BGap`/`Match`），现有 Java 命名将被重命名。

## 层 0 — seq-smith（算法层，Java 自行实现）

| seq-smith 方法 | 签名要点 | 状态 |
|---|---|---|
| `encode` | `(seq: str, alphabet: str) -> bytes` | ✗ |
| `decode` | `(bytes, alphabet) -> str` | ✗ |
| `make_score_matrix` | `(alphabet, match, mismatch, *, ambiguous, ambiguous_match_score) -> int[][]` | ✗ |
| `local_align` | `(a, b, matrix, gap_open, gap_extend) -> Alignment` | △ 需改 affine gap |
| `local_align_many` | 批量，`num_threads` | ✗ |
| `global_align` | Needleman-Wunsch + affine | ✗ |
| `global_align_many` | 批量 | ✗ |
| `local_global_align` | 半全局 + affine | △ 需改 affine gap |
| `local_global_align_many` | 批量 | ✗ |
| `overlap_align` | 两端 gap 不罚 | ✗ |
| `overlap_align_many` | 批量 | ✗ |
| `top_k_ungapped_local_align` | `(a,b,matrix,k,filter_overlap_a,filter_overlap_b)` | ✗ |
| `top_k_ungapped_local_align_many` | 批量 | ✗ |
| `top_k_ungapped_local_align_kmer` | kmer 加速版 | ✗ |
| `Alignment` | `score` + `stats` + `fragments` | △ 需加 stats |
| `AlignmentStats` | 6 个统计字段 | ✗ |
| `AlignmentFragment` | `(fragment_type, sa_start, sb_start, len)` | △ 重命名 type |
| `FragmentType` | `AGap`/`BGap`/`Match` | △ 重命名 |
| `generate_cigar` | `(alignment) -> str` | ✗ |
| `format_alignment_ascii` | `(a,b,fragments,alphabet) -> (str,str)` | ✗ |

## 层 1 — normalize

| 方法 | 状态 |
|---|---|
| `strip_spans(text)` | ✗ |
| `nfkd_alnum(c)` | △ 内嵌，需暴露 |
| `normalize_strict(text, *, strip_html)` | △ 缺 strip_html |
| `normalize_loose(text, *, strip_html)` | △ 缺 strip_html |
| `ALIGN_ALPHABET_STRICT` / `_LOOSE` | ✗ |
| `SCORE_MATRIX_STRICT` / `_LOOSE` | ✗ |

## 层 2 — range_ops

| 方法 | 状态 |
|---|---|
| `subtract_ranges` / `union_ranges` / `intersect_ranges` | △ 内部用 Guava，需暴露等价方法 |
| `in_range` / `overlaps` / `contained` | ✗ |

## 层 3 — 数据模型

| 类型 | 状态 |
|---|---|
| `BBox(top,left,bottom,right)` | ✓（`BBoxLocation`） |
| `Anchor(text, page, boxes)` | △ 需提供 anchorite 兼容视图 |
| `SpanAnchor(span, page, box)` | ✗ |
| `StrippedMarkdown(plain_text, validation_map)` | ✗ |

## 层 4 — align 核心（bbox_alignment）

| 逻辑 | 状态 |
|---|---|
| 文档分片（`<!--page-->` 分割） | ✗ |
| 迭代循环（ungapped 第一轮 → gapped） | ✗ |
| 唯一性筛选（top-2 分数比） | ✗ |
| fragment 分裂收敛 | ✗ |
| span 分配（精确匹配比例/顺序一致性/新覆盖） | △ 部分 |

## 层 5 — annotate / strip / resolve（__init__）

| 方法 | 状态 |
|---|---|
| `annotate`（含 math 吸附） | △ 缺 math 吸附 |
| `strip` | ✗ |
| `resolve`（迭代 masking） | △ 缺 masking |
| `resolve_quote` | ✗ |
| `is_quote_grounded` | ✗ |
| `locate_quote_span` | ✗ |

## 层 6 — markdown 工具

| 方法 | 状态 |
|---|---|
| `renumber_markers(chunks)` | ✗ |
| `parse_markdown_segments(md)` | ✗ |
| `MarkdownSegment` | ✗ |

## 层 7 — PDF 路径（需 PDFBox）

| 方法 | 状态 |
|---|---|
| `pdf_atoms`（Atom/AtomIndex/PageData/extract/build_index/bbox_from_atoms/line_bboxes） | ✗ |
| `PdfIndex` | ✗ |
| `md_association.associate` | ✗ |
| `document.chunks` / `DocumentChunk` | ✗ |
| `chained_alignment` | ✗ |

## 层 8 — 编排

| 方法 | 状态 |
|---|---|
| `process_document` | ✗ |
| `AlignmentResult` | ✗ |
| `providers`（MarkdownProvider/AnchorProvider/MarkdownAnchorProvider） | ✗ |

## 实施顺序（依赖序）

1. 层 0 seq-smith：affine gap（Gotoh）重构 4 种对齐 + top-k + many + encode/decode/score_matrix/cigar/ascii + AlignmentStats + 命名统一
2. 层 1 normalize：strip_spans + strip_html + 常量
3. 层 2 range_ops 方法面
4. 层 3 数据模型兼容层
5. 层 4 align 完整迭代
6. 层 5 annotate/strip/resolve 完整
7. 层 6 markdown 工具
8. 层 7 PDF 路径（PDFBox）
9. 层 8 编排
