package com.ancorit.core;

/**
 * An HTML/DOM element reference, expressed as a CSS selector (or XPath).
 */
public record SelectorLocation(String selector) implements Location {
  @Override
  public String kind() {
    return "selector";
  }
}
