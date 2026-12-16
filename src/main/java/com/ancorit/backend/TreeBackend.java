package com.ancorit.backend;

import com.ancorit.core.SelectorLocation;
import com.ancorit.core.TextNormalizer;
import com.ancorit.core.TextUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.DataNode;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

/**
 * Tree-structure backend: turns a tree-shaped document into {@link TextUnit}s
 * carrying {@link SelectorLocation}s (node paths).
 *
 * <p>Covers any hierarchical document:
 * <ul>
 *   <li>HTML — located by full CSS path ({@code html:nth-of-type(1) > body:nth-of-type(1) > p:nth-of-type(1)},
 *       or short-circuited at the nearest ancestor {@code #id})
 *   <li>XML — located by XPath ({@code /html[1]/body[1]/root[1]/tag[1]})
 * </ul>
 *
 * <p>Mirrors anchorit-rs: both inputs are parsed with the HTML DOM parser;
 * HTML extracts block-element text in DOM order (a block's descendant text is
 * not descended into further), XML extracts every leaf element's text.
 * {@code <script>}/{@code <style>} are never selected as blocks on their own.
 */
public final class TreeBackend {

  private static final Set<String> BLOCK_TAGS =
      Set.of(
          "p", "h1", "h2", "h3", "h4", "h5", "h6", "li", "td", "th", "blockquote", "dt", "dd",
          "figcaption", "caption");

  private TreeBackend() {}

  /** HTML document; each block located by its full CSS selector path. */
  public static List<TextUnit> fromHtml(String html) {
    Document doc = Jsoup.parse(html);
    List<TextUnit> units = new ArrayList<>();
    int[] order = {0};
    walk(doc, units, order, false);
    return units;
  }

  /** XML document; each leaf element located by an XPath. */
  public static List<TextUnit> fromXml(String xml) {
    Document doc = Jsoup.parse(xml);
    List<TextUnit> units = new ArrayList<>();
    int[] order = {0};
    walk(doc, units, order, true);
    return units;
  }

  private static void walk(Node node, List<TextUnit> units, int[] order, boolean xmlMode) {
    if (xmlMode) {
      if (node instanceof Element el) {
        boolean hasElemChild = false;
        for (Node child : el.childNodes()) {
          if (child instanceof Element) {
            hasElemChild = true;
            break;
          }
        }
        if (hasElemChild) {
          for (Node child : el.childNodes()) {
            walk(child, units, order, true);
          }
          return;
        }
        String text = TextNormalizer.rustTrim(nodeText(el));
        if (!text.isEmpty()) {
          units.add(new TextUnit(text, new SelectorLocation(xpath(el)), order[0]++));
        }
      } else {
        for (Node child : node.childNodes()) {
          walk(child, units, order, true);
        }
      }
      return;
    }

    if (node instanceof Element el && BLOCK_TAGS.contains(el.normalName())) {
      String text = TextNormalizer.rustTrim(nodeText(el));
      if (!text.isEmpty()) {
        units.add(new TextUnit(text, new SelectorLocation(cssPath(el)), order[0]++));
      }
      return;
    }
    for (Node child : node.childNodes()) {
      walk(child, units, order, false);
    }
  }

  /** Concatenate all descendant text nodes (and script/style data), preserving whitespace. */
  private static String nodeText(Node node) {
    StringBuilder out = new StringBuilder();
    collectText(node, out);
    return out.toString();
  }

  private static void collectText(Node node, StringBuilder out) {
    if (node instanceof TextNode tn) {
      out.append(tn.getWholeText());
    } else if (node instanceof DataNode dn) {
      out.append(dn.getWholeData());
    } else {
      for (Node child : node.childNodes()) {
        collectText(child, out);
      }
    }
  }

  /** 1-based index among element siblings with the same tag name. */
  private static int nthOfType(Element el) {
    String tag = el.normalName();
    Element parent = el.parent();
    if (parent == null) {
      return 1;
    }
    int count = 0;
    for (Element sibling : parent.children()) {
      if (sibling.normalName().equals(tag)) {
        count++;
      }
      if (sibling == el) {
        break;
      }
    }
    return Math.max(1, count);
  }

  /** CSS path: {@code html:nth-of-type(1) > ... > #id > ...}; stops at the first ancestor with an id. */
  private static String cssPath(Element el) {
    List<String> parts = new ArrayList<>();
    Element cur = el;
    while (cur != null) {
      if (!(cur instanceof Document)) {
        String id = cur.id();
        if (!id.isEmpty()) {
          parts.add("#" + id);
          break;
        }
        parts.add(cur.normalName() + ":nth-of-type(" + nthOfType(cur) + ")");
      }
      cur = cur.parent();
    }
    Collections.reverse(parts);
    return String.join(" > ", parts);
  }

  /** XPath like {@code /html[1]/body[1]/root[1]/tag[2]}. */
  private static String xpath(Element el) {
    List<String> parts = new ArrayList<>();
    Element cur = el;
    while (cur != null) {
      if (!(cur instanceof Document)) {
        String tag = cur.normalName();
        if (!tag.startsWith("#")) {
          parts.add(tag + "[" + nthOfType(cur) + "]");
        }
      }
      cur = cur.parent();
    }
    Collections.reverse(parts);
    return "/" + String.join("/", parts);
  }
}
