package com.ancorit.backend;

import com.ancorit.core.BBoxLocation;
import com.ancorit.core.TextNormalizer;
import com.ancorit.core.TextUnit;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Visual/spatial backend: turns OCR JSON with bounding boxes into
 * {@link TextUnit}s carrying {@link BBoxLocation}s.
 *
 * <p>Covers any 2-D visual layout source — PDF pages, TIFF scans, PNG/JPEG
 * images — whose text was located by an OCR engine. Input shapes:
 * <ul>
 *   <li>a generic rect list — {@code [{"text", "page", "rect": [t,l,b,r]}, ...]}
 *   <li>Google Document AI — a {@code document} object with
 *       {@code pages[].blocks[].paragraphs[].lines[]}
 * </ul>
 *
 * {@code page} maps to the unit's {@code sourceIndex} — a page index for
 * multi-page PDF/TIFF, or {@code 0} for a single image.
 */
public final class VisualBackend {

  private VisualBackend() {}

  /** Generic rect list; {@code rect} is {@code [top,left,bottom,right]} in 0-1000 space. */
  public static List<TextUnit> fromRects(String json) throws IOException {
    return fromRectsWith(json, "tlbr", 1.0);
  }

  /**
   * Generic rect list with explicit coordinate layout/scale.
   *
   * @param layout {@code "tlbr"} (default), {@code "ltrb"}, or {@code "ltwh"}
   * @param scale  multiplier applied to every coordinate (pass {@code 1000} for
   *               0-1 normalized input)
   */
  public static List<TextUnit> fromRects(String json, String layout, double scale) throws IOException {
    return fromRectsWith(json, layout, scale);
  }

  /** Rust {@code from_rects_with}: malformed rect entries (wrong length) are skipped, not fatal. */
  private static List<TextUnit> fromRectsWith(String json, String layout, double scale)
      throws IOException {
    JsonNode root = BackendJson.readRoot(json);
    List<TextUnit> units = new ArrayList<>();
    if (root != null && root.isArray()) {
      for (JsonNode item : root) {
        String text = BackendJson.str(item, "text", "");
        if (text.isEmpty()) {
          continue;
        }
        int page = BackendJson.asI32(BackendJson.i64Or(item, "page", 0L));
        JsonNode boxNode = BackendJson.field(item, "rect");
        if (boxNode == null) {
          boxNode = BackendJson.field(item, "bbox");
        }
        List<Double> coords = new ArrayList<>();
        if (boxNode != null && boxNode.isArray()) {
          for (JsonNode v : boxNode) {
            coords.add(BackendJson.asF64(v));
          }
        }
        if (coords.size() != 4) {
          continue;
        }
        units.add(new TextUnit(text, makeBBox(coords, layout, scale), page));
      }
    }
    return units;
  }

  /** Google Document AI {@code document} JSON, extracted at line granularity. */
  public static List<TextUnit> fromGoogleDocumentAi(String json) throws IOException {
    JsonNode document = BackendJson.readRoot(json);
    String fullText = BackendJson.str(document, "text", "");
    List<TextUnit> units = new ArrayList<>();

    JsonNode pages = BackendJson.field(document, "pages");
    if (pages == null || !pages.isArray()) {
      return units;
    }
    for (JsonNode page : pages) {
      int pageNo =
          BackendJson.asI32(BackendJson.i64Or(page, "pageNumber", 1L)) - 1;
      JsonNode blocks = BackendJson.field(page, "blocks");
      if (blocks == null || !blocks.isArray()) {
        continue;
      }
      for (JsonNode block : blocks) {
        JsonNode paragraphs = BackendJson.field(block, "paragraphs");
        if (paragraphs == null || !paragraphs.isArray()) {
          continue;
        }
        for (JsonNode paragraph : paragraphs) {
          JsonNode lines = BackendJson.field(paragraph, "lines");
          if (lines == null || !lines.isArray()) {
            continue;
          }
          for (JsonNode line : lines) {
            JsonNode layout = BackendJson.field(line, "layout");
            JsonNode boundingPoly = BackendJson.field(layout, "boundingPoly");
            JsonNode verticesField = BackendJson.field(boundingPoly, "normalizedVertices");
            if (verticesField == null || !verticesField.isArray()) {
              continue;
            }
            JsonNode textSegments =
                BackendJson.field(BackendJson.field(layout, "textAnchor"), "textSegments");
            String text;
            if (textSegments != null && textSegments.isArray()) {
              JsonNode first = textSegments.size() > 0 ? textSegments.get(0) : null;
              JsonNode last =
                  textSegments.size() > 0 ? textSegments.get(textSegments.size() - 1) : null;
              long start = parseIndex(BackendJson.field(first, "startIndex"), 0L);
              long end = parseIndex(BackendJson.field(last, "endIndex"), start);
              text = rustUtf8Slice(fullText, start, end);
            } else {
              text = BackendJson.str(line, "text", "");
            }
            if (!text.isEmpty()) {
              units.add(new TextUnit(text, verticesToBBox(verticesField), pageNo));
            }
          }
        }
      }
    }
    return units;
  }

  /** Convert a 4-element coordinate tuple to a {@link BBoxLocation}. */
  public static BBoxLocation makeBBox(List<Double> coords, String layout, double scale) {
    if (coords.size() != 4) {
      throw new IllegalArgumentException("expected 4 coordinates, got " + coords.size());
    }
    double a = coords.get(0) * scale;
    double b = coords.get(1) * scale;
    double c = coords.get(2) * scale;
    double d = coords.get(3) * scale;
    double top;
    double left;
    double bottom;
    double right;
    switch (layout) {
      case "tlbr" -> {
        top = a;
        left = b;
        bottom = c;
        right = d;
      }
      case "ltrb" -> {
        top = b;
        left = a;
        bottom = d;
        right = c;
      }
      case "ltwh" -> {
        top = b;
        left = a;
        bottom = b + d;
        right = a + c;
      }
      default ->
          throw new IllegalArgumentException(
              "unknown layout " + layout + "; use tlbr, ltrb, or ltwh");
    }
    return new BBoxLocation(
        TextNormalizer.rustRoundToInt(top),
        TextNormalizer.rustRoundToInt(left),
        TextNormalizer.rustRoundToInt(bottom),
        TextNormalizer.rustRoundToInt(right));
  }

  /** Rust {@code layout.textAnchor.textSegments[].startIndex/endIndex} parse. */
  private static long parseIndex(JsonNode node, long fallback) {
    if (node == null || !node.isTextual()) {
      return fallback;
    }
    Long value = TextNormalizer.parseRustUsize(node.textValue());
    return value == null ? fallback : value;
  }

  /** Rust {@code str::get(start..end).unwrap_or("")}: UTF-8 byte indices, char-boundary checked. */
  private static String rustUtf8Slice(String fullText, long start, long end) {
    if (start < 0 || end < 0 || start > end) {
      return "";
    }
    byte[] bytes = fullText.getBytes(StandardCharsets.UTF_8);
    if (end > bytes.length) {
      return "";
    }
    int s = (int) start;
    int e = (int) end;
    if (!isUtf8Boundary(bytes, s) || !isUtf8Boundary(bytes, e)) {
      return "";
    }
    return new String(bytes, s, e - s, StandardCharsets.UTF_8);
  }

  private static boolean isUtf8Boundary(byte[] bytes, int index) {
    if (index == 0 || index == bytes.length) {
      return true;
    }
    return (bytes[index] & 0xC0) != 0x80;
  }

  private static BBoxLocation verticesToBBox(JsonNode vertices) {
    double minX = Double.MAX_VALUE;
    double minY = Double.MAX_VALUE;
    double maxX = -Double.MAX_VALUE;
    double maxY = -Double.MAX_VALUE;
    for (JsonNode v : vertices) {
      double x = BackendJson.asF64(BackendJson.field(v, "x"));
      double y = BackendJson.asF64(BackendJson.field(v, "y"));
      minX = Math.min(minX, x);
      minY = Math.min(minY, y);
      maxX = Math.max(maxX, x);
      maxY = Math.max(maxY, y);
    }
    return new BBoxLocation(
        TextNormalizer.rustRoundToInt(minY * 1000.0),
        TextNormalizer.rustRoundToInt(minX * 1000.0),
        TextNormalizer.rustRoundToInt(maxY * 1000.0),
        TextNormalizer.rustRoundToInt(maxX * 1000.0));
  }
}
