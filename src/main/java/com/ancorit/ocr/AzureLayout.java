package com.ancorit.ocr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Azure Document Intelligence (prebuilt-layout) 适配器：把 Azure 的
 * {@code pages[].words[]}（含 content/span/polygon）转成 FFI 层的 generic units JSON。
 *
 * <p>与 anchorit-rs 的 {@code tests/common/mod.rs::azure_words_to_units} 一一对应：
 * 词按 (page, offset) 排序，source_index = page*100000 + 全局序；词间空格如实编码进
 * 前一个词的 text（方案 E）；bbox 取 polygon 四点的 min/max，英寸坐标 ×100 四舍五入。
 */
public final class AzureLayout {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private AzureLayout() {}

  public static String toUnitsJson(String azureJson) {
    try {
      JsonNode root = MAPPER.readTree(azureJson);
      String content = root.path("content").asText("");

      final class Word {
        final int page;
        final int offset;
        final int len;
        final String text;
        final double[] poly;

        Word(int page, int offset, int len, String text, double[] poly) {
          this.page = page;
          this.offset = offset;
          this.len = len;
          this.text = text;
          this.poly = poly;
        }
      }

      List<Word> words = new ArrayList<>();
      for (JsonNode page : root.path("pages")) {
        int pn = page.path("pageNumber").asInt(1) - 1;
        for (JsonNode w : page.path("words")) {
          String text = w.path("content").asText("");
          int off = w.path("span").path("offset").asInt(0);
          int len = w.path("span").path("length").asInt(0);
          JsonNode polyNode = w.path("polygon");
          double[] poly = new double[polyNode.size()];
          for (int i = 0; i < poly.length; i++) {
            poly[i] = polyNode.get(i).asDouble(0.0);
          }
          words.add(new Word(pn, off, len, text, poly));
        }
      }
      words.sort(
          Comparator.comparingInt((Word w) -> w.page).thenComparingInt(w -> w.offset));

      ArrayNode out = MAPPER.createArrayNode();
      for (int i = 0; i < words.size(); i++) {
        Word w = words.get(i);
        String t = w.text;
        // 方案 E：若与下一词之间有空格，把尾随空格放进本词 text。
        if (i + 1 < words.size()) {
          int nextOff = words.get(i + 1).offset;
          int gap = nextOff - (w.offset + w.len);
          if (gap > 0) {
            String between = content.substring(w.offset + w.len, nextOff);
            if (between.contains(" ")) {
              t = t + " ";
            }
          }
        }

        double[] p = w.poly;
        double left = Double.POSITIVE_INFINITY;
        double right = Double.NEGATIVE_INFINITY;
        double top = Double.POSITIVE_INFINITY;
        double bottom = Double.NEGATIVE_INFINITY;
        for (int k = 0; k + 1 < p.length; k += 2) {
          left = Math.min(left, p[k]);
          right = Math.max(right, p[k]);
          top = Math.min(top, p[k + 1]);
          bottom = Math.max(bottom, p[k + 1]);
        }

        ObjectNode u = out.addObject();
        u.put("text", t);
        u.put("kind", "bbox");
        u.put("top", Math.round(top * 100.0));
        u.put("left", Math.round(left * 100.0));
        u.put("bottom", Math.round(bottom * 100.0));
        u.put("right", Math.round(right * 100.0));
        u.put("source_index", w.page * 100000 + i);
      }
      return MAPPER.writeValueAsString(out);
    } catch (Exception e) {
      throw new IllegalArgumentException("bad Azure layout JSON", e);
    }
  }
}
