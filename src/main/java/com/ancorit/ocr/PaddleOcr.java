package com.ancorit.ocr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Upper-layer adapter: PaddleOCR result JSON -> generic units JSON.
 *
 * <p>The FFI layer ({@code ancorit_annotate} / {@code ancorit_locate}) is
 * backend-agnostic and only accepts units of the shape
 * {@code [{"text","kind","source_index", ...kind-specific fields}]}. This class
 * owns the PaddleOCR-specific knowledge and lives in the caller, so the native
 * core never has to know which OCR engine produced the data.
 */
public final class PaddleOcr {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private PaddleOcr() {}

  /**
   * Convert a PaddleOCR result JSON into the generic units JSON expected by the
   * FFI layer.
   *
   * <p>Input: {@code {"documents":[{"metadata":{"page_number","blocks":[{"text","bbox":{"x","y","width","height"}}]}}]}}
   * Output: {@code [{"text","kind":"bbox","top","left","bottom","right","source_index"}]}
   * with pixel-space, rounded coordinates.
   */
  public static String toUnitsJson(String ocrJson) {
    try {
      JsonNode root = MAPPER.readTree(ocrJson);
      ArrayNode out = MAPPER.createArrayNode();
      for (JsonNode doc : root.path("documents")) {
        int page = doc.path("metadata").path("page_number").asInt(1) - 1;
        for (JsonNode block : doc.path("metadata").path("blocks")) {
          String text = block.path("text").asText("").trim();
          if (text.isEmpty()) {
            continue;
          }
          JsonNode bbox = block.path("bbox");
          double x = bbox.path("x").asDouble(0.0);
          double y = bbox.path("y").asDouble(0.0);
          double w = bbox.path("width").asDouble(0.0);
          double h = bbox.path("height").asDouble(0.0);

          ObjectNode unit = out.addObject();
          unit.put("text", text);
          unit.put("kind", "bbox");
          unit.put("top", Math.round(y));
          unit.put("left", Math.round(x));
          unit.put("bottom", Math.round(y + h));
          unit.put("right", Math.round(x + w));
          unit.put("source_index", page);
        }
      }
      return MAPPER.writeValueAsString(out);
    } catch (Exception e) {
      throw new IllegalArgumentException("bad PaddleOCR JSON", e);
    }
  }
}
