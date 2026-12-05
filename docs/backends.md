# 接入新 Backend 指南

本文档说明如何为 ancorit 接入一个新的数据源（PDF/OCR、Excel、HTML、音频之外的任何东西）。

## 1. Backend 的职责：一句话

**Backend 只做一件事——把「源」里的文本和位置，提取成一个 `List<TextUnit>`。**

之后的对齐、注入、反查全部由核心完成，backend 不参与、也不需要理解它们。

```
源 ──backend──▶ List<TextUnit> ──core──▶ 带 data-location 的文本 + 反查
                    │
                    └─ 你的全部工作在这里
```

## 2. 核心接口速查

一个 backend 需要知道的核心类型只有三个：

```java
// 位置（sealed，四种内建类型；不够用可新增，见第 6 节）
public sealed interface Location
    permits TimeLocation, BBoxLocation, CellLocation, SelectorLocation {}

// 源文本单元：源里一段文本 + 它在源里的位置 + 阅读顺序
public record TextUnit(String text, Location location, int sourceIndex) {
    public TextUnit(String text, Location location) { this(text, location, -1); }
}

// 四种内建位置
record TimeLocation(long startMs, long endMs) implements Location {}
record BBoxLocation(int top, int left, int bottom, int right) implements Location {}
record CellLocation(String sheet, int row, int col, int endRow, int endCol) implements Location {}
record SelectorLocation(String selector) implements Location {}
```

对齐管线的入口（backend 不需要直接调用，但要知道它们的存在）：

```java
// 对齐：源单元 -> 派生文本中的 span
List<AlignedSpan> spans = AlignmentEngine.align(derivedText, units, AlignOptions.defaults());

// 注入 data-location 标签
String anchored = Annotator.annotate(derivedText, spans);

// 反查：一句 quote -> 源位置
List<Location> locs = Resolver.resolve(derivedText, spans, quote);

// 或直接用门面
String anchored = Ancorit.annotate(derivedText, units);
List<Location> locs = Ancorit.resolve(derivedText, units, quote);
```

## 3. 接入步骤（通用）

1. **确定「位置」类型**：源的定位信息是什么？时间（音频）、坐标（PDF/图片）、单元格（表格）、选择器（HTML）？优先复用上面四种内建 `Location`；都不合适再新增（见第 6 节）。
2. **确定文本粒度**：一个 `TextUnit` 对应源里的什么？行、句子、词、单元格、DOM 文本节点？
3. **实现提取函数**：`源 -> List<TextUnit>`。
4. **设置 `sourceIndex`**：按阅读顺序给每个 `TextUnit` 递增编号。这一步很重要——核心用它做顺序一致性约束（第 N 个单元必须映射到第 N-1 个之后）。
5. **统一单位/坐标系**：在 backend 内把源的单位转换成内建约定（时间用毫秒，bbox 用 0–1000 归一化）。
6. **跑通 + 测试**：见第 7 节。

## 4. 示例一：PDF / OCR bbox backend

复用 `BBoxLocation`。假设 OCR 已经给出**行级**结果，坐标是归一化到 0–1000 的 `(top, left, bottom, right)`：

```java
package com.ancorit.backend;

import com.ancorit.core.BBoxLocation;
import com.ancorit.core.TextUnit;
import java.util.ArrayList;
import java.util.List;

/** 一行 OCR 结果（坐标已归一化到 0-1000）。 */
public record OcrLine(String text, int page, int top, int left, int bottom, int right) {}

public final class PdfBackend {
    private PdfBackend() {}

    public static List<TextUnit> fromLines(List<OcrLine> lines) {
        List<TextUnit> units = new ArrayList<>();
        int order = 0;
        for (OcrLine line : lines) {
            units.add(new TextUnit(
                line.text(),
                new BBoxLocation(line.top(), line.left(), line.bottom(), line.right()),
                order++));
        }
        return units;
    }
}
```

> **关于 page**：内建的 `BBoxLocation` 没有 page 字段。如果需要跨页定位，有两个选择：
> - 给 `BBoxLocation` 加一个 `page` 字段（会波及所有构造点）；
> - 新增一个 `PageBBoxLocation(top, left, bottom, right, page)`（推荐，见第 6 节）。
>
> 如果整个文档只有一页、或每页单独处理，page 可以省略。

## 5. 示例二：Excel cell backend

复用 `CellLocation`。按「先行后列」的阅读顺序编号：

```java
package com.ancorit.backend;

import com.ancorit.core.CellLocation;
import com.ancorit.core.TextUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class SpreadsheetBackend {
    private SpreadsheetBackend() {}

    /** cell: sheet 名 + 0 索引行列 + 单元格文本。 */
    public record Cell(String sheet, int row, int col, String text) {}

    public static List<TextUnit> fromCells(List<Cell> cells) {
        // 先行后列排序，保证阅读顺序
        List<Cell> ordered = new ArrayList<>(cells);
        ordered.sort(Comparator.comparingInt(Cell::row).thenComparingInt(Cell::col));

        List<TextUnit> units = new ArrayList<>();
        int order = 0;
        for (Cell c : ordered) {
            if (c.text() == null || c.text().isBlank()) continue;
            units.add(new TextUnit(
                c.text(),
                new CellLocation(c.sheet(), c.row(), c.col(), c.row() + 1, c.col() + 1),
                order++));
        }
        return units;
    }
}
```

> 合并单元格范围用 `CellLocation(sheet, row, col, endRow, endCol)` 的半开区间形式，单个单元格就是 `row+1`/`col+1`。

## 6. 示例三：HTML selector backend

复用 `SelectorLocation`。用 jsoup（需加依赖 `org.jsoup:jsoup`）遍历文本节点，用元素的 CSS selector 作位置：

```java
package com.ancorit.backend;

import com.ancorit.core.SelectorLocation;
import com.ancorit.core.TextUnit;
import java.util.ArrayList;
import java.util.List;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

public final class HtmlBackend {
    private HtmlBackend() {}

    /** 返回有意义的文本块（段落、标题、列表项、单元格），跳过脚本/样式。 */
    public static List<TextUnit> fromHtml(String html) {
        Document doc = Jsoup.parse(html);
        List<TextUnit> units = new ArrayList<>();
        int order = 0;

        for (Element el : doc.select("p, h1, h2, h3, h4, h5, h6, li, td, th, blockquote")) {
            String text = el.text();
            if (text.isBlank()) continue;
            units.add(new TextUnit(text, new SelectorLocation(el.cssSelector()), order++));
        }
        return units;
    }
}
```

> `cssSelector()` 对静态 HTML 稳定；若文档结构会变，可换成 XPath（`el.cssSelector()` 换成你构造的 XPath 字符串），`SelectorLocation` 只存字符串，不关心具体是哪种选择器。

## 7. 新增一种 Location 类型

当内建四种不够用（例如带 page 的 bbox、地理坐标、3D 坐标）时，三步新增：

```java
// 1. 新建 record，实现 Location
public record PageBBoxLocation(int page, int top, int left, int bottom, int right)
        implements Location {
    @Override public String kind() { return "page-bbox"; }
}

// 2. 把它加进 Location 的 permits 列表
public sealed interface Location
    permits TimeLocation, BBoxLocation, CellLocation, SelectorLocation, PageBBoxLocation {}

// 3. 在 Locations.encode 里加一个序列化分支
case PageBBoxLocation p ->
    "page-bbox:" + p.page() + "," + p.top() + "," + p.left() + "," + p.bottom() + "," + p.right();
```

对齐核心完全不知道也不关心 Location 的具体类型——这就是泛化的意义：**新增位置类型不需要改任何对齐代码。**

## 8. 约定与陷阱

- **`sourceIndex` 一定要设**：这是顺序一致性的依据。音频按时间、PDF 按阅读顺序、表格按行优先、HTML 按 DOM 顺序递增。缺了它，核心无法约束"前面的源单元映射到前面的位置"。
- **单位归一化在 backend 内完成**：时间是毫秒（`long`），bbox 是 0–1000 归一化整数。像素坐标要在 backend 里 `× 1000 / 页面宽高`。
- **文本不必与派生文本完全一致**：对齐是模糊的（NFKD 归一化 + 半全局比对），OCR 错字、标点差异、大小写都会被容忍。
- **粒度权衡**：`TextUnit` 越短（词级），定位越精确但越容易歧义（文中重复词）；越长（句段级），越唯一但定位越粗。音频 backend 默认用 segment 级就是为此。
- **反查有最短长度门槛**：`Resolver` 默认 `minScore=15`，短于约 15 个匹配字符的 quote 会返回空（防误匹配）。短 quote 需调低 `minScore`。
- **派生文本 vs 源文本**：`AlignmentEngine.align(derivedText, units)` 的第一个参数是**派生文本**（LLM 整理后的、你要加锚点的那份），第二个参数才是 backend 从源提取的单元。方向别反。

## 9. 测试清单

接入新 backend 后，用这几条验证：

1. **提取正确**：`fromXxx(...)` 返回的 `TextUnit` 数量、文本、位置、`sourceIndex` 递增正确。
2. **对齐**：`AlignmentEngine.align(derived, units, options)` 返回的 span 数量 == 预期，且 `location()` 与源一致。
3. **注入**：`Annotator.annotate(derived, spans)` 含预期的 `data-location="..."`，且标签外文本不受污染。
4. **反查**：`Resolver.resolve(derived, spans, quote)` 对一句能从派生文本里读出的 quote 返回正确位置。
5. **顺序**：把两个单元的 `sourceIndex` 交换，验证顺序约束确实生效（后出现的单元不会被分配在前面的位置）。

参考现有测试：`src/test/java/com/ancorit/AncoritEndToEndTest.java`（端到端）和 `src/test/java/com/ancorit/backend/AudioBackendTest.java`（backend 提取）。
