package com.ancorit.backend;

import com.ancorit.core.SelectorLocation;
import com.ancorit.core.TextUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

/**
 * Tree-structure backend: turns a tree-shaped document into {@link TextUnit}s
 * carrying {@link SelectorLocation}s (node paths).
 *
 * <p>Covers any hierarchical document:
 * <ul>
 *   <li>HTML — located by CSS selector (jsoup {@code cssSelector()})
 *   <li>XML — located by XPath ({@code /root/tag[i]/...})
 * </ul>
 *
 * <p>HTML extracts meaningful text blocks (paragraphs, headings, list items,
 * table cells, ...) in DOM order. XML extracts every leaf element's text.
 * {@code <script>}/{@code <style>} are never selected in HTML.
 */
public final class TreeBackend {

  private static final String BLOCK_SELECTOR =
      "p, h1, h2, h3, h4, h5, h6, li, td, th, blockquote, dt, dd, figcaption, caption";

  private TreeBackend() {}

  /** HTML document; each block located by its unique CSS selector. */
  public static List<TextUnit> fromHtml(String html) {
    Document doc = Jsoup.parse(html);
    return fromDocument(doc, Element::cssSelector);
  }

  /** XML document; each leaf element located by an XPath. */
  public static List<TextUnit> fromXml(String xml) {
    Document doc = Jsoup.parse(xml, "", Parser.xmlParser());
    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    for (Element el : doc.getAllElements()) {
      if (!el.children().isEmpty()) {
        continue;
      }
      String text = el.ownText().strip();
      if (text.isEmpty()) {
        continue;
      }
      units.add(new TextUnit(text, new SelectorLocation(xpath(el)), order++));
    }
    return units;
  }

  private static List<TextUnit> fromDocument(Document doc, Function<Element, String> path) {
    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    for (Element el : doc.select(BLOCK_SELECTOR)) {
      String text = el.text();
      if (text.isBlank()) {
        continue;
      }
      units.add(new TextUnit(text, new SelectorLocation(path.apply(el)), order++));
    }
    return units;
  }

  /** Build an XPath like {@code /root/tag[2]/sub[1]} for a leaf element. */
  private static String xpath(Element el) {
    Deque<String> parts = new ArrayDeque<>();
    Element cur = el;
    while (cur != null) {
      String tag = cur.tagName();
      if (tag.startsWith("#")) {
        cur = cur.parent(); // skip the synthetic document/fragment node
        continue;
      }
      int index = 1;
      Element sib = cur.previousElementSibling();
      while (sib != null) {
        if (sib.tagName().equals(tag)) {
          index++;
        }
        sib = sib.previousElementSibling();
      }
      parts.push(tag + "[" + index + "]");
      cur = cur.parent();
    }
    return "/" + String.join("/", parts);
  }
}
