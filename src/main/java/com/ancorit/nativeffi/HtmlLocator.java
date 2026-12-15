package com.ancorit.nativeffi;

import com.ancorit.core.SelectorLocation;
import com.ancorit.core.TextUnit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * HTML → 叶子块 {@link TextUnit}（selector 定位）→ Rust locate → 前端可用的命中列表。
 *
 * <p>一个命中是 {@code {selector, offset, length}}：{@code selector} 唯一选中一个元素，
 * {@code offset}/{@code length} 标记字段值在该元素文本（等价于浏览器 {@code textContent}）
 * 内的 UTF-16 区间。后端不碰 DOM 高亮，前端拿到这些命中后自行用 Range 渲染。
 */
public final class HtmlLocator {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** 参与切分的块级标签；只取「叶子块」（没有块级后代），避免嵌套重叠。 */
  private static final Set<String> BLOCK_TAGS =
      Set.of(
          "div", "p", "h1", "h2", "h3", "h4", "h5", "h6", "li", "td", "th", "tr",
          "table", "blockquote", "dt", "dd", "section", "article", "header", "footer",
          "main", "aside", "nav", "ul", "ol", "dl", "pre", "form", "fieldset",
          "figure", "figcaption");

  /** 第二次定位（纯文本）用的值级覆盖率阈值，宽松以容忍 LLM 改写。 */
  private static final double VALUE_COVERAGE = 0.5;

  /** 一个前端可用的命中：selector + 元素文本内的 UTF-16 区间。 */
  public record SelectorHit(String selector, int offset, int length, String text) {}

  private HtmlLocator() {}

  /** 判断元素是否含有块级后代（不含自身）。 */
  private static boolean hasBlockDescendant(Element el) {
    for (Element child : el.children()) {
      if (BLOCK_TAGS.contains(child.tagName()) || hasBlockDescendant(child)) {
        return true;
      }
    }
    return false;
  }

  /** HTML → 叶子块 TextUnit 列表，每个 unit 的 selector 唯一指向一个元素。 */
  static List<TextUnit> toUnits(String html) {
    Document doc = Jsoup.parse(html);
    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    for (Element el : doc.getAllElements()) {
      if (!BLOCK_TAGS.contains(el.tagName())) {
        continue;
      }
      // 有块级后代则不是叶子块，跳过；其文本会由内层叶子块各自覆盖。
      if (hasBlockDescendant(el)) {
        continue;
      }
      // wholeText() ≈ textContent：保留原始空白，保证 offset 与浏览器 textContent 一致。
      String text = el.wholeText();
      if (text.isBlank()) {
        continue;
      }
      units.add(new TextUnit(text, new SelectorLocation(el.cssSelector()), order++));
    }
    return units;
  }

  /** HTML → Rust FFI 期望的 units JSON（selector 类型）。 */
  public static String toUnitsJson(String html) {
    try {
      ArrayNode out = MAPPER.createArrayNode();
      for (TextUnit u : toUnits(html)) {
        SelectorLocation loc = (SelectorLocation) u.location();
        ObjectNode node = out.addObject();
        node.put("text", u.text());
        node.put("kind", loc.kind());
        node.put("selector", loc.selector());
        node.put("source_index", u.sourceIndex());
      }
      return MAPPER.writeValueAsString(out);
    } catch (Exception e) {
      throw new IllegalArgumentException("serialize units", e);
    }
  }

  /**
   * 定位字段值：两次调用 Rust —— 第一次块级（precise=false）用 context 选中元素，
   * 第二次把选中元素的文本包装成单 unit，精确拿到 value 在元素文本内的偏移。
   */
  public static List<SelectorHit> locate(String html, String context, String value) {
    Document doc = Jsoup.parse(html);
    String unitsJson = toUnitsJson(html);

    // 第一次：块级定位，返回 context 命中的 selector（不带偏移）。
    String first = NativeAncorit.locate(unitsJson, context, value, false);
    List<SelectorHit> hits = new ArrayList<>();
    try {
      for (JsonNode m : MAPPER.readTree(first)) {
        if (!"selector".equals(m.path("kind").asText())) {
          continue;
        }
        String selector = m.path("selector").asText();
        Element el = doc.selectFirst(selector);
        if (el == null) {
          continue;
        }
        // 第二次：在元素文本内定位 value（纯 Java 字符串匹配，不依赖 Rust 返回偏移）。
        int[] span = locateInElement(el.wholeText(), value);
        if (span == null) {
          continue; // value 不在这个元素里（context 覆盖但 value 未命中）
        }
        hits.add(new SelectorHit(selector, span[0], span[1] - span[0], el.wholeText()));
      }
      return hits;
    } catch (Exception e) {
      throw new IllegalArgumentException("parse locate result", e);
    }
  }

  /** 第二次调用：offset 单 unit + precise=1，返回 value 在文本内的 char 区间，转 UTF-16。 */
  private static int[] locateInElement(String text, String value) {
    try {
      ObjectNode unit = MAPPER.createObjectNode();
      unit.put("text", text);
      unit.put("kind", "offset");
      unit.put("offset_start", 0);
      unit.put("offset_end", text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
      unit.put("source_index", 0);
      String single = MAPPER.writeValueAsString(MAPPER.createArrayNode().add(unit));
      String result = NativeAncorit.locate(single, value, value, true, VALUE_COVERAGE);
      for (JsonNode m : MAPPER.readTree(result)) {
        if (!"offset".equals(m.path("kind").asText())) {
          continue;
        }
        int cs = m.path("offset_start").asInt();
        int ce = m.path("offset_end").asInt();
        int us = text.offsetByCodePoints(0, cs);
        int ue = text.offsetByCodePoints(0, ce);
        if (us < ue) {
          return new int[] {us, ue};
        }
      }
      return null;
    } catch (Exception e) {
      return null;
    }
  }

  /** 模拟维基百科首页的 HTML（字段值取自 test2 OCR content 的主要文本）。 */
  public static String sampleHtml() {
    return """
        <div id="mw-page">
          <h1 id="firstHeading">维基百科，<span>自由的</span>百科全书</h1>
          <p class="tagline">海纳百川，<b>有容乃大</b></p>
          <p class="slogan">人人可编辑的自由百科全书</p>
          <p class="stats">已有1,570,700篇条目</p>

          <h2>导航</h2>
          <ul class="nav">
            <li>首页</li>
            <li>分类索引</li>
            <li>特色内容</li>
            <li>随机条目</li>
            <li>关于维基百科</li>
            <li>联络我们</li>
          </ul>

          <h2>特色列表</h2>
          <p>2002年大西洋飓风季是一次活跃程度在中等水平的大西洋飓风季，共计形成了12个获得命名的风暴。</p>
          <p>飓风季从2002年6月1日正式开始，同年11月30日结束。全季共产生了14个热带气旋。</p>
          <p>其他典范条目：勃兰登堡级战列舰－飓风文斯－心灵融合</p>

          <h2>你知道吗？</h2>
          <p>哪三口位于台湾高雄市冈山区的井有被清朝官员以剑、蔗车破坏的风水传说？</p>
          <p>日本哪一名歌人与其父藤原道雅同为中古三十六歌仙？</p>

          <h2>优良条目</h2>
          <p>斯托克顿和达灵顿铁路是1825年至1863年间在英格兰东北部营业的铁路公司。</p>
          <p>它是世界上第一条使用蒸汽机车的公共铁路。</p>

          <h2>每日图片</h2>
          <p>一名极地科学潜水员在南极洲迪蒙·迪维尔站的冰井中。</p>

          <h2>新闻动态</h2>
          <ul class="news">
            <li>中国甘肃省白银市会宁县发生Ms 5.8级地震，至少61人死亡，逾140人受伤。</li>
            <li>塞尔维亚首都贝尔格莱德市巴里奇镇的一家军工厂发生的剧烈爆炸，至少11人死亡。</li>
            <li>美国威斯康星州密尔沃基的伊斯兰达瓦中心发生枪击案，造成1死1伤。</li>
          </ul>

          <h2>历史上的今天</h2>
          <ul class="history">
            <li>1791年《美国宪法》第一条至第十条修正案获得批准。</li>
            <li>1891年詹姆斯·奈史密斯提出篮球运动的相关规则。</li>
            <li>1970年苏联空间探测器金星7号成功于金星表面着陆。</li>
            <li>1980年台湾新竹科学工业园区正式成立。</li>
          </ul>

          <h2>动态热门</h2>
          <ul class="hot">
            <li>娜然</li>
            <li>我们的蓝调时光</li>
            <li>梁杰财遇害案</li>
          </ul>

          <h2>参与维基百科</h2>
          <p>维基百科是一个多语言、内容自由、任何人都能参与的协作计划。</p>
          <p>中文维基百科的成长依靠您的参与。</p>

          <table class="portal">
            <tr><td>分类</td><td>主题</td><td>求助</td></tr>
            <tr><td>入门</td><td>沙盒</td><td>捐款</td></tr>
          </table>
        </div>
        """;
  }

  /** 36 个模拟 LLM 提取的字段：{字段名, context, value}。 */
  public static String[][] sampleFields() {
    return new String[][] {
      {"title", "维基百科，自由的百科全书", "自由的百科全书"},
      {"motto", "海纳百川，有容乃大", "有容乃大"},
      {"slogan", "人人可编辑的自由百科全书", "自由百科全书"},
      {"articleCount", "已有1,570,700篇条目", "1,570,700"},
      {"nav_home", "首页", "首页"},
      {"nav_index", "分类索引", "分类索引"},
      {"nav_featured", "特色内容", "特色内容"},
      {"nav_random", "随机条目", "随机条目"},
      {"nav_about", "关于维基百科", "关于维基百科"},
      {"nav_contact", "联络我们", "联络我们"},
      {"hurricane_name", "2002年大西洋飓风季是一次活跃程度在中等水平的大西洋飓风季，共计形成了12个获得命名的风暴", "2002年大西洋飓风季"},
      {"hurricane_storms", "2002年大西洋飓风季是一次活跃程度在中等水平的大西洋飓风季，共计形成了12个获得命名的风暴", "12个获得命名的风暴"},
      {"hurricane_start", "飓风季从2002年6月1日正式开始", "2002年6月1日"},
      {"hurricane_end", "同年11月30日结束", "11月30日"},
      {"hurricane_total", "全季共产生了14个热带气旋", "14个热带气旋"},
      {"featured_article", "其他典范条目：勃兰登堡级战列舰－飓风文斯－心灵融合", "勃兰登堡级战列舰"},
      {"dyk_kaohsiung", "哪三口位于台湾高雄市冈山区的井有被清朝官员以剑、蔗车破坏的风水传说？", "台湾高雄市冈山区"},
      {"dyk_poet", "日本哪一名歌人与其父藤原道雅同为中古三十六歌仙？", "中古三十六歌仙"},
      {"railway", "斯托克顿和达灵顿铁路是1825年至1863年间在英格兰东北部营业的铁路公司。", "斯托克顿和达灵顿铁路"},
      {"railway_period", "斯托克顿和达灵顿铁路是1825年至1863年间在英格兰东北部营业的铁路公司。", "1825年至1863年"},
      {"railway_first", "它是世界上第一条使用蒸汽机车的公共铁路。", "世界上第一条使用蒸汽机车的公共铁路"},
      {"daily_diver", "一名极地科学潜水员在南极洲迪蒙·迪维尔站的冰井中。", "极地科学潜水员"},
      {"quake", "中国甘肃省白银市会宁县发生Ms 5.8级地震，至少61人死亡，逾140人受伤。", "5.8级地震"},
      {"quake_deaths", "中国甘肃省白银市会宁县发生Ms 5.8级地震，至少61人死亡，逾140人受伤。", "61人死亡"},
      {"belgrade", "塞尔维亚首都贝尔格莱德市巴里奇镇的一家军工厂发生的剧烈爆炸，至少11人死亡。", "贝尔格莱德市"},
      {"shooting", "美国威斯康星州密尔沃基的伊斯兰达瓦中心发生枪击案，造成1死1伤。", "伊斯兰达瓦中心"},
      {"constitution", "1791年《美国宪法》第一条至第十条修正案获得批准。", "美国宪法"},
      {"basketball", "1891年詹姆斯·奈史密斯提出篮球运动的相关规则。", "詹姆斯·奈史密斯"},
      {"venus", "1970年苏联空间探测器金星7号成功于金星表面着陆。", "金星7号"},
      {"hsinchu", "1980年台湾新竹科学工业园区正式成立。", "新竹科学工业园区"},
      {"hot_1", "娜然", "娜然"},
      {"hot_2", "我们的蓝调时光", "我们的蓝调时光"},
      {"hot_3", "梁杰财遇害案", "梁杰财遇害案"},
      {"participate", "维基百科是一个多语言、内容自由、任何人都能参与的协作计划。", "任何人都能参与的协作计划"},
      {"chinese_growth", "中文维基百科的成长依靠您的参与。", "中文维基百科的成长"},
      {"portal_cell", "沙盒", "沙盒"},
    };
  }

  /** 模拟 LLM 改写的字段（value 与原文有空白/标点/大小写/删减差异）。 */
  public static String[][] sampleRewrittenFields() {
    return new String[][] {
      {"rw_punct", "1891年詹姆斯·奈史密斯提出篮球运动的相关规则。", "詹姆斯奈史密斯"},
      {"rw_space", "中国甘肃省白银市会宁县发生Ms 5.8级地震，至少61人死亡，逾140人受伤。", "5.8 级地震"},
      {"rw_trim", "2002年大西洋飓风季是一次活跃程度在中等水平的大西洋飓风季，共计形成了12个获得命名的风暴。", "大西洋飓风季"},
      {"rw_case", "中国甘肃省白银市会宁县发生Ms 5.8级地震，至少61人死亡，逾140人受伤。", "ms 5.8级地震"},
      {"rw_dash", "其他典范条目：勃兰登堡级战列舰－飓风文斯－心灵融合", "勃兰登堡级战列舰 飓风文斯"},
      {"rw_pad", "它是世界上第一条使用蒸汽机车的公共铁路。", "世界上第一条 使用蒸汽机车的 公共铁路"},
    };
  }

  public static void main(String[] args) {
    String html = sampleHtml();
    String[][] fields = sampleFields();

    System.out.println("=== 叶子块 units 数量 ===");
    System.out.println(toUnits(html).size());

    System.out.println("\n=== LLM 提取字段回标结果 ===");
    int hit = 0;
    for (String[] f : fields) {
      List<SelectorHit> hits = locate(html, f[1], f[2]);
      if (hits.isEmpty()) {
        System.out.printf("[MISS] %s = %s%n", f[0], f[2]);
        continue;
      }
      hit++;
      for (SelectorHit h : hits) {
        System.out.printf("[OK] %-16s = %-20s @ %s [%d,%d)%n",
            f[0], f[2], h.selector(), h.offset(), h.offset() + h.length());
      }
    }
    System.out.printf("%n命中 %d/%d 个字段%n", hit, fields.length);

    System.out.println("\n=== LLM 改写字段（模糊回标） ===");
    int rwHit = 0;
    for (String[] f : sampleRewrittenFields()) {
      List<SelectorHit> hits = locate(html, f[1], f[2]);
      if (hits.isEmpty()) {
        System.out.printf("[MISS] %s = %s%n", f[0], f[2]);
        continue;
      }
      rwHit++;
      for (SelectorHit h : hits) {
        String excerpt = h.text().substring(h.offset(), h.offset() + h.length());
        System.out.printf("[OK] %-12s = %-22s → 命中原文「%s」%n", f[0], f[2], excerpt);
      }
    }
    System.out.printf("%n改写命中 %d/%d 个字段%n", rwHit, sampleRewrittenFields().length);
  }
}
