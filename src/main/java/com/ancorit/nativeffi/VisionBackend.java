package com.ancorit.nativeffi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Visual/OCR backend in Java: converts OCR JSON (bounding boxes) into the
 * units-JSON shape consumed by the Rust core via {@link NativeAncorit}.
 *
 * <p>The Rust core is backend-free; this class is the backend adapter living on
 * the Java side. Input: {@code [{"text","page","rect":[t,l,b,r]}, ...]}.
 */
public final class VisionBackend {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private VisionBackend() {}

  /** Convert an OCR rect list to FFI units JSON (kind=bbox). */
  public static String toUnitsJson(String ocrJson, String layout, double scale) {
    try {
      JsonNode root = MAPPER.readTree(ocrJson);
      ArrayNode units = MAPPER.createArrayNode();
      int order = 0;
      for (JsonNode item : root) {
        String text = item.path("text").asText();
        if (text.isBlank()) {
          continue;
        }
        int page = item.path("page").asInt(0);
        JsonNode box = item.has("rect") ? item.get("rect") : item.get("bbox");
        if (box == null || box.size() != 4) {
          continue;
        }
        double a = box.get(0).asDouble() * scale;
        double b = box.get(1).asDouble() * scale;
        double c = box.get(2).asDouble() * scale;
        double d = box.get(3).asDouble() * scale;
        double top, left, bottom, right;
        switch (layout) {
          case "ltrb" -> { left = a; top = b; right = c; bottom = d; }
          case "ltwh" -> { left = a; top = b; right = a + c; bottom = b + d; }
          default -> { top = a; left = b; bottom = c; right = d; } // tlbr
        }
        ObjectNode u = units.addObject();
        u.put("text", text);
        u.put("kind", "bbox");
        u.put("top", Math.round(top));
        u.put("left", Math.round(left));
        u.put("bottom", Math.round(bottom));
        u.put("right", Math.round(right));
        u.put("source_index", order++);
      }
      return MAPPER.writeValueAsString(units);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  /** OCR rect list -> anchored Markdown (via the Rust core). */
  public static String annotate(String markdown, String ocrJson) {
    return NativeAncorit.annotate(markdown, toUnitsJson(ocrJson, "tlbr", 1.0));
  }
}
