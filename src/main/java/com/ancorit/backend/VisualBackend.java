package com.ancorit.backend;

import com.ancorit.core.BBoxLocation;
import com.ancorit.core.TextUnit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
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
 * {@code page} maps to the unit's {@code sourceIndex} (reading order) — a page
 * index for multi-page PDF/TIFF, or {@code 0} for a single image.
 */
public final class VisualBackend {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private VisualBackend() {}

  /** Generic rect list; {@code rect} is {@code [top,left,bottom,right]} in 0-1000 space. */
  public static List<TextUnit> fromRects(String json) throws IOException {
    return fromRects(json, "tlbr", 1.0);
  }

  /**
   * Generic rect list with explicit coordinate layout/scale.
   *
   * @param layout {@code "tlbr"} (default), {@code "ltrb"}, or {@code "ltwh"}
   * @param scale  multiplier applied to every coordinate (pass {@code 1000} for
   *               0-1 normalized input)
   */
  public static List<TextUnit> fromRects(String json, String layout, double scale) throws IOException {
    JsonNode root = MAPPER.readTree(json);
    List<TextUnit> units = new ArrayList<>();
    for (JsonNode item : root) {
      String text = item.path("text").asText();
      if (text.isBlank()) {
        continue;
      }
      int page = item.path("page").asInt(0);
      JsonNode boxNode = item.has("rect") ? item.get("rect") : item.get("bbox");
      BBoxLocation box = makeBBox(toDoubles(boxNode), layout, scale);
      units.add(new TextUnit(text, box, page));
    }
    return units;
  }

  /** Google Document AI {@code document} JSON, extracted at line granularity. */
  public static List<TextUnit> fromGoogleDocumentAi(String json) throws IOException {
    JsonNode document = MAPPER.readTree(json);
    String fullText = document.path("text").asText(null);
    List<TextUnit> units = new ArrayList<>();

    for (JsonNode page : document.path("pages")) {
      int pageNo = page.path("pageNumber").asInt(1) - 1;
      for (JsonNode block : page.path("blocks")) {
        for (JsonNode paragraph : block.path("paragraphs")) {
          for (JsonNode line : paragraph.path("lines")) {
            JsonNode layout = line.path("layout");
            JsonNode vertices = layout.path("boundingPoly").path("normalizedVertices");
            if (vertices.isMissingNode() || vertices.isEmpty()) {
              vertices = layout.path("bounding_poly").path("normalized_vertices");
            }
            if (vertices.isEmpty()) {
              continue;
            }
            String text = segmentText(fullText, layout.path("textAnchor").path("textSegments"));
            if (text == null) {
              text = line.path("text").asText(null);
            }
            if (text == null || text.isBlank()) {
              continue;
            }
            units.add(new TextUnit(text, verticesToBBox(vertices), pageNo));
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
    double top, left, bottom, right;
    switch (layout) {
      case "tlbr" -> {
        top = a;
        left = b;
        bottom = c;
        right = d;
      }
      case "ltrb" -> {
        left = a;
        top = b;
        right = c;
        bottom = d;
      }
      case "ltwh" -> {
        left = a;
        top = b;
        right = a + c;
        bottom = b + d;
      }
      default -> throw new IllegalArgumentException("unknown layout " + layout + "; use tlbr, ltrb, or ltwh");
    }
    return new BBoxLocation(
        (int) Math.round(top), (int) Math.round(left), (int) Math.round(bottom), (int) Math.round(right));
  }

  private static List<Double> toDoubles(JsonNode node) {
    List<Double> out = new ArrayList<>();
    for (JsonNode v : node) {
      out.add(v.asDouble());
    }
    return out;
  }

  private static BBoxLocation verticesToBBox(JsonNode vertices) {
    double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
    for (JsonNode v : vertices) {
      double x = v.path("x").asDouble();
      double y = v.path("y").asDouble();
      minX = Math.min(minX, x);
      minY = Math.min(minY, y);
      maxX = Math.max(maxX, x);
      maxY = Math.max(maxY, y);
    }
    // normalizedVertices are 0-1; scale to 0-1000, (top,left,bottom,right)
    return new BBoxLocation(
        (int) Math.round(minY * 1000),
        (int) Math.round(minX * 1000),
        (int) Math.round(maxY * 1000),
        (int) Math.round(maxX * 1000));
  }

  private static String segmentText(String fullText, JsonNode segments) {
    if (fullText == null || segments.isEmpty()) {
      return null;
    }
    int start = segments.get(0).path("startIndex").asInt(0);
    int end = segments.get(segments.size() - 1).path("endIndex").asInt(start);
    if (start >= end || end > fullText.length()) {
      return null;
    }
    return fullText.substring(start, end);
  }
}
