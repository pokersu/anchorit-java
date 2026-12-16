package com.ancorit.ocr;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Upper-layer adapter: PaddleOCR result JSON -> generic units JSON — the Java
 * counterpart of Rust {@code main.rs::paddleocr_to_units}.
 */
public final class PaddleOcr {

  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

  private PaddleOcr() {}

  /**
   * Convert a PaddleOCR result JSON into the generic units JSON expected by the
   * FFI layer.
   *
   * <p>Coordinates are normalized by the page's maximum x/y extent (at least
   * 1.0) into 0-1000 space and rounded like Rust, matching
   * {@code paddleocr_to_units}.
   */
  public static String toUnitsJson(String ocrJson) {
    final JsonNode root;
    try {
      root = MAPPER.readTree(ocrJson);
    } catch (Exception e) {
      throw new IllegalArgumentException("invalid paddleocr json", e);
    }
    if (root == null || root.isMissingNode()) {
      throw new IllegalArgumentException("invalid paddleocr json");
    }
    ArrayNode out = MAPPER.createArrayNode();
    JsonNode documents = field(root, "documents");
    if (documents != null && documents.isArray()) {
      for (JsonNode doc : documents) {
        JsonNode metadata = field(doc, "metadata");
        long pageNumber = asI64(field(metadata, "page_number"));
        int page = (int) (pageNumber - 1);
        JsonNode blocks = field(metadata, "blocks");
        if (blocks == null || !blocks.isArray()) {
          continue;
        }
        double maxX = 1.0;
        double maxY = 1.0;
        for (JsonNode b : blocks) {
          JsonNode bb = field(b, "bbox");
          double x = asF64(field(bb, "x"));
          double y = asF64(field(bb, "y"));
          double w = asF64(field(bb, "width"));
          double h = asF64(field(bb, "height"));
          maxX = Math.max(maxX, x + w);
          maxY = Math.max(maxY, y + h);
        }
        for (JsonNode b : blocks) {
          JsonNode textNode = field(b, "text");
          String text = textNode != null && textNode.isTextual()
              ? RustCompat.trim(textNode.textValue()) : "";
          if (text.isEmpty()) {
            continue;
          }
          JsonNode bb = field(b, "bbox");
          double x = asF64(field(bb, "x"));
          double y = asF64(field(bb, "y"));
          double w = asF64(field(bb, "width"));
          double h = asF64(field(bb, "height"));
          ObjectNode unit = out.addObject();
          unit.put("text", text);
          unit.put("kind", "bbox");
          unit.put("top", RustCompat.roundToInt(y / maxY * 1000.0));
          unit.put("left", RustCompat.roundToInt(x / maxX * 1000.0));
          unit.put("bottom", RustCompat.roundToInt((y + h) / maxY * 1000.0));
          unit.put("right", RustCompat.roundToInt((x + w) / maxX * 1000.0));
          unit.put("source_index", page);
        }
      }
    }
    try {
      return MAPPER.writeValueAsString(out);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static JsonNode field(JsonNode obj, String name) {
    if (obj == null || !obj.isObject()) {
      return null;
    }
    JsonNode v = obj.get(name);
    return (v == null || v.isNull()) ? null : v;
  }

  private static long asI64(JsonNode node) {
    if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
      return 1L;
    }
    return node.longValue();
  }

  private static double asF64(JsonNode node) {
    if (node == null || !node.isNumber()) {
      return 0.0;
    }
    return node.doubleValue();
  }
}
