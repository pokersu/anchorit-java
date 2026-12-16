package com.ancorit.ocr;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Azure Document Intelligence (prebuilt-layout) adapter — the Java counterpart
 * of Rust {@code tests/common/mod.rs::azure_words_to_units}: converts
 * {@code pages[].words[]} (content/span/polygon) into generic units JSON.
 */
public final class AzureLayout {

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

  private AzureLayout() {}

  public static String toUnitsJson(String azureJson) {
    try {
      JsonNode root = MAPPER.readTree(azureJson);
      if (root == null || root.isMissingNode()) {
        throw new IllegalArgumentException("EOF while parsing a value");
      }
      String content = asStr(field(root, "content"), "");
      int[] contentChars = content.codePoints().toArray();

      final class Word {
        final int page;
        final long offset;
        final long len;
        final String text;
        final double[] poly;

        Word(int page, long offset, long len, String text, double[] poly) {
          this.page = page;
          this.offset = offset;
          this.len = len;
          this.text = text;
          this.poly = poly;
        }
      }

      List<Word> words = new ArrayList<>();
      JsonNode pages = field(root, "pages");
      if (pages != null && pages.isArray()) {
        for (JsonNode page : pages) {
          int pn = asI32(asI64(field(page, "pageNumber"), 1L)) - 1;
          JsonNode wordsNode = field(page, "words");
          if (wordsNode == null || !wordsNode.isArray()) {
            continue;
          }
          for (JsonNode w : wordsNode) {
            String text = asStr(field(w, "content"), "");
            JsonNode span = field(w, "span");
            long off = asI64(field(span, "offset"), 0L);
            long len = asI64(field(span, "length"), 0L);
            JsonNode polyNode = field(w, "polygon");
            List<Double> filtered = new ArrayList<>();
            if (polyNode != null && polyNode.isArray()) {
              for (JsonNode x : polyNode) {
                if (x.isNumber()) {
                  filtered.add(x.doubleValue());
                }
              }
            }
            double[] poly = new double[filtered.size()];
            for (int i = 0; i < poly.length; i++) {
              poly[i] = filtered.get(i);
            }
            words.add(new Word(pn, off, len, text, poly));
          }
        }
      }
      words.sort(
          Comparator.comparingInt((Word w) -> w.page).thenComparingLong(w -> w.offset));

      ArrayNode out = MAPPER.createArrayNode();
      for (int i = 0; i < words.size(); i++) {
        Word w = words.get(i);
        String t = w.text;
        // 方案 E：若与下一词之间有空格，把尾随空格放进本词 text。
        if (i + 1 < words.size()) {
          long nextOff = words.get(i + 1).offset;
          long gap = nextOff - (w.offset + w.len);
          if (gap > 0) {
            int from = Math.toIntExact(w.offset + w.len);
            int to = Math.toIntExact(nextOff);
            String between = new String(contentChars, from, to - from);
            if (between.contains(" ")) {
              t = t + " ";
            }
          }
        }

        double[] p = w.poly;
        double left = Math.min(Math.min(p[0], p[2]), Math.min(p[4], p[6]));
        double right = Math.max(Math.max(p[0], p[2]), Math.max(p[4], p[6]));
        double top = Math.min(Math.min(p[1], p[3]), Math.min(p[5], p[7]));
        double bottom = Math.max(Math.max(p[1], p[3]), Math.max(p[5], p[7]));

        ObjectNode u = out.addObject();
        u.put("text", t);
        u.put("kind", "bbox");
        u.put("top", RustCompat.roundToInt(top * 100.0));
        u.put("left", RustCompat.roundToInt(left * 100.0));
        u.put("bottom", RustCompat.roundToInt(bottom * 100.0));
        u.put("right", RustCompat.roundToInt(right * 100.0));
        u.put("source_index", w.page * 100000 + i);
      }
      return MAPPER.writeValueAsString(out);
    } catch (Exception e) {
      throw new IllegalArgumentException("bad Azure layout JSON", e);
    }
  }

  private static JsonNode field(JsonNode obj, String name) {
    if (obj == null || !obj.isObject()) {
      return null;
    }
    JsonNode v = obj.get(name);
    return (v == null || v.isNull()) ? null : v;
  }

  private static String asStr(JsonNode node, String def) {
    return node != null && node.isTextual() ? node.textValue() : def;
  }

  private static long asI64(JsonNode node, long def) {
    if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
      return def;
    }
    return node.longValue();
  }

  private static int asI32(long v) {
    return (int) v;
  }
}
