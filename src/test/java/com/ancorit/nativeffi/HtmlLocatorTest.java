package com.ancorit.nativeffi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.nativeffi.HtmlLocator.SelectorHit;
import java.util.List;
import org.junit.jupiter.api.Test;

class HtmlLocatorTest {

  @Test
  void toUnitsKeepsLeafBlocksOnly() {
    String html = "<div><p>para one</p><p>para two</p></div>";
    var units = HtmlLocator.toUnits(html);
    // div 有块级后代，不是叶子块；只有两个 p。
    assertEquals(2, units.size());
    assertEquals("para one", units.get(0).text());
    assertEquals("para two", units.get(1).text());
    assertTrue(units.get(0).location() instanceof com.ancorit.core.SelectorLocation);
  }

  @Test
  void locateReturnsSelectorOffsetLength() {
    String html = "<div id='order'><p>订单号：LM-8891</p></div>";
    List<SelectorHit> hits = HtmlLocator.locate(html, "订单号：LM-8891", "LM-8891");
    assertEquals(1, hits.size());
    SelectorHit h = hits.get(0);
    assertTrue(h.selector().contains("p"));
    assertEquals("LM-8891", h.text().substring(h.offset(), h.offset() + h.length()));
  }

  @Test
  void locateSpanAcrossInlineElements() {
    String html = "<h1>维基百科，<span>自由的</span>百科全书</h1>";
    List<SelectorHit> hits = HtmlLocator.locate(html, "维基百科，自由的百科全书", "自由的百科全书");
    assertEquals(1, hits.size());
    SelectorHit h = hits.get(0);
    assertTrue(h.selector().contains("h1"));
    assertEquals("自由的百科全书", h.text().substring(h.offset(), h.offset() + h.length()));
  }

  @Test
  void locateAcrossInlineElementsInOneBlock() {
    String html = "<p>订单号：<b>LM-</b><i>8891</i></p>";
    List<SelectorHit> hits = HtmlLocator.locate(html, "订单号：LM-8891", "LM-8891");
    assertEquals(1, hits.size());
    SelectorHit h = hits.get(0);
    assertTrue(h.selector().contains("p"));
    assertEquals("LM-8891", h.text().substring(h.offset(), h.offset() + h.length()));
  }

  @Test
  void locateTableCell() {
    String html = "<table><tr><td>沙盒</td></tr></table>";
    List<SelectorHit> hits = HtmlLocator.locate(html, "沙盒", "沙盒");
    assertEquals(1, hits.size());
    assertTrue(hits.get(0).selector().contains("td"));
  }

  @Test
  void locateNumericAndMixedValues() {
    String html = "<p>已有1,570,700篇条目</p><p>发生Ms 5.8级地震</p>";
    List<SelectorHit> count = HtmlLocator.locate(html, "已有1,570,700篇条目", "1,570,700");
    assertEquals(1, count.size());
    assertEquals("1,570,700",
        count.get(0).text().substring(count.get(0).offset(), count.get(0).offset() + count.get(0).length()));

    List<SelectorHit> quake = HtmlLocator.locate(html, "发生Ms 5.8级地震", "5.8级");
    assertEquals(1, quake.size());
    assertEquals("5.8级",
        quake.get(0).text().substring(quake.get(0).offset(), quake.get(0).offset() + quake.get(0).length()));
  }

  @Test
  void locateAcrossAnchor() {
    String html = "<p>12月15日：<a href='#'>柴门霍夫日</a>（世界语文化）</p>";
    List<SelectorHit> hits = HtmlLocator.locate(html, "12月15日：柴门霍夫日", "柴门霍夫日");
    assertEquals(1, hits.size());
    SelectorHit h = hits.get(0);
    assertEquals("柴门霍夫日", h.text().substring(h.offset(), h.offset() + h.length()));
  }

  @Test
  void contextDisambiguatesRepeatedValue() {
    String html = "<div><p>维基百科是一个自由的百科全书</p><p>关于维基百科的更多信息</p></div>";
    List<SelectorHit> first = HtmlLocator.locate(html, "维基百科是一个自由的百科全书", "维基百科");
    List<SelectorHit> second = HtmlLocator.locate(html, "关于维基百科的更多信息", "维基百科");
    assertEquals(1, first.size());
    assertEquals(1, second.size());
    // context 把同一个 value 消歧到不同的元素
    assertNotEquals(first.get(0).selector(), second.get(0).selector());
    assertEquals("维基百科", first.get(0).text().substring(first.get(0).offset(), first.get(0).offset() + first.get(0).length()));
    assertEquals("维基百科", second.get(0).text().substring(second.get(0).offset(), second.get(0).offset() + second.get(0).length()));
  }

  @Test
  void allSampleFieldsLocate() {
    String html = HtmlLocator.sampleHtml();
    String[][] fields = HtmlLocator.sampleFields();
    int hit = 0;
    for (String[] f : fields) {
      List<SelectorHit> hits = HtmlLocator.locate(html, f[1], f[2]);
      if (hits.isEmpty()) {
        System.err.println("MISS: " + f[0] + " = " + f[2]);
        continue;
      }
      hit++;
      for (SelectorHit h : hits) {
        String excerpt = h.text().substring(h.offset(), h.offset() + h.length());
        assertEquals(f[2], excerpt, "字段 " + f[0] + " 命中文段不符");
      }
    }
    assertEquals(36, hit, "应 36 个字段全部命中");
  }

  @Test
  void allRewrittenFieldsLocate() {
    String html = HtmlLocator.sampleHtml();
    String[][] fields = HtmlLocator.sampleRewrittenFields();
    int hit = 0;
    for (String[] f : fields) {
      List<SelectorHit> hits = HtmlLocator.locate(html, f[1], f[2]);
      if (hits.isEmpty()) {
        System.err.println("MISS: " + f[0] + " = " + f[2]);
        continue;
      }
      hit++;
      for (SelectorHit h : hits) {
        String excerpt = h.text().substring(h.offset(), h.offset() + h.length());
        assertEquals(norm(f[2]), norm(excerpt), "字段 " + f[0] + " 归一化后不符");
      }
    }
    assertEquals(fields.length, hit, "改写字段应全部命中");
  }

  /** 归一化：小写 + 去非字母数字（保留中文），用于改写字段的断言。 */
  private static String norm(String s) {
    return s.toLowerCase().codePoints()
        .filter(Character::isLetterOrDigit)
        .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
        .toString();
  }
}
