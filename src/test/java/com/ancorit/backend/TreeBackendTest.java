package com.ancorit.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ancorit.core.SelectorLocation;
import com.ancorit.core.TextUnit;
import java.util.List;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;

class TreeBackendTest {

  @Test
  void extractsBlocksInDomOrder() {
    String html = "<h1>Title</h1><p>Para one.</p><p>Para two.</p>";
    List<TextUnit> units = TreeBackend.fromHtml(html);
    assertEquals(3, units.size());
    assertEquals("Title", units.get(0).text());
    assertEquals("Para one.", units.get(1).text());
    assertEquals("Para two.", units.get(2).text());
    assertEquals(0, units.get(0).sourceIndex());
    assertEquals(2, units.get(2).sourceIndex());
  }

  @Test
  void skipsScriptAndStyle() {
    String html = "<p>Visible</p><script>var x = 1;</script><style>p {}</style>";
    List<TextUnit> units = TreeBackend.fromHtml(html);
    assertEquals(1, units.size());
    assertEquals("Visible", units.get(0).text());
  }

  @Test
  void extractsListItemsAndCells() {
    String html = "<ul><li>item one</li><li>item two</li></ul><table><tr><td>cell</td></tr></table>";
    List<TextUnit> units = TreeBackend.fromHtml(html);
    assertEquals(3, units.size());
    assertEquals("item one", units.get(0).text());
    assertEquals("item two", units.get(1).text());
    assertEquals("cell", units.get(2).text());
  }

  @Test
  void selectorLocatesOriginalElement() {
    String html = "<div id='content'><p>Hello world</p></div>";
    List<TextUnit> units = TreeBackend.fromHtml(html);
    SelectorLocation loc = (SelectorLocation) units.get(0).location();
    Document doc = Jsoup.parse(html);
    // the selector resolves back to the same element
    assertEquals("Hello world", doc.select(loc.selector()).text());
  }

  @Test
  void skipsBlankBlocks() {
    String html = "<p> </p><p>kept</p>";
    List<TextUnit> units = TreeBackend.fromHtml(html);
    assertEquals(1, units.size());
    assertEquals("kept", units.get(0).text());
  }

  @Test
  void fromXmlExtractsLeafElements() {
    String xml = """
        <root>
          <title>Doc title</title>
          <items>
            <item id="1">First item</item>
            <item id="2">Second item</item>
          </items>
        </root>
        """;
    List<TextUnit> units = TreeBackend.fromXml(xml);
    assertEquals(3, units.size());
    assertEquals("Doc title", units.get(0).text());
    assertEquals("First item", units.get(1).text());
    assertEquals("Second item", units.get(2).text());
    // XPath locates each leaf uniquely (HTML parser wraps the fragment in html/body,
    // matching anchorit-rs Html::parse_document).
    assertEquals(
        "/html[1]/body[1]/root[1]/title[1]",
        ((SelectorLocation) units.get(0).location()).selector());
    assertEquals(
        "/html[1]/body[1]/root[1]/items[1]/item[1]",
        ((SelectorLocation) units.get(1).location()).selector());
    assertEquals(
        "/html[1]/body[1]/root[1]/items[1]/item[2]",
        ((SelectorLocation) units.get(2).location()).selector());
  }

  @Test
  void fromXmlSkipsEmptyLeaves() {
    String xml = "<root><a></a><b>kept</b></root>";
    List<TextUnit> units = TreeBackend.fromXml(xml);
    assertEquals(1, units.size());
    assertEquals("kept", units.get(0).text());
  }
}
