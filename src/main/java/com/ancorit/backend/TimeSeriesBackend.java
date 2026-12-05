package com.ancorit.backend;

import com.ancorit.core.TextUnit;
import com.ancorit.core.TimeLocation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Time-series backend: turns timestamped text fragments into {@link TextUnit}s
 * carrying {@link TimeLocation}s.
 *
 * <p>Covers any time-ordered source — audio (STT), video (subtitles), meeting
 * transcripts, event logs. Input formats:
 * <ul>
 *   <li>generic timed segments — {@code [{"text", "start", "end"}, ...]} in seconds
 *   <li>Whisper-style STT — {@code {"segments": [{"text","start","end","words":[...]}]}}
 *   <li>SubRip (.srt) subtitles — {@code HH:MM:SS,mmm --> HH:MM:SS,mmm}
 * </ul>
 * Times are stored as milliseconds ({@link TimeLocation}).
 */
public final class TimeSeriesBackend {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private TimeSeriesBackend() {}

  /** Granularity for Whisper-style input. */
  public enum Level {
    SEGMENT,
    WORD
  }

  /** Generic timed segments: {@code [{"text","start","end"}]}, times in seconds. */
  public static List<TextUnit> fromSegments(String json) throws IOException {
    JsonNode root = MAPPER.readTree(json);
    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    for (JsonNode item : root) {
      String text = item.path("text").asText();
      if (text.isBlank()) {
        continue;
      }
      long startMs = toMs(item, "start");
      long endMs = toMs(item, "end");
      units.add(new TextUnit(text, new TimeLocation(startMs, endMs), order++));
    }
    return units;
  }

  /** Whisper-style STT JSON, at segment granularity by default. */
  public static List<TextUnit> fromWhisper(String json) throws IOException {
    return fromWhisper(json, Level.SEGMENT);
  }

  /** Whisper-style STT JSON, at segment or word granularity. */
  public static List<TextUnit> fromWhisper(String json, Level level) throws IOException {
    JsonNode root = MAPPER.readTree(json);
    List<TextUnit> units = new ArrayList<>();
    int order = 0;

    for (JsonNode segment : root.path("segments")) {
      if (level == Level.SEGMENT) {
        String text = segment.path("text").asText();
        if (text.isBlank()) {
          continue;
        }
        units.add(new TextUnit(text, new TimeLocation(toMs(segment, "start"), toMs(segment, "end")), order++));
      } else {
        for (JsonNode word : segment.path("words")) {
          String text = word.path("word").asText();
          if (text.isBlank()) {
            continue;
          }
          units.add(new TextUnit(text, new TimeLocation(toMs(word, "start"), toMs(word, "end")), order++));
        }
      }
    }
    return units;
  }

  /** SubRip (.srt) subtitles: {@code HH:MM:SS,mmm --> HH:MM:SS,mmm}. */
  public static List<TextUnit> fromSrt(String srt) {
    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    for (String block : srt.split("\\R\\s*\\R")) {
      String[] lines = block.split("\\R");
      for (int i = 0; i < lines.length; i++) {
        if (!lines[i].contains("-->")) {
          continue;
        }
        String[] parts = lines[i].split("\\s*-->\\s*");
        if (parts.length < 2) {
          continue;
        }
        long startMs = srtTimestampToMs(parts[0].strip());
        long endMs = srtTimestampToMs(parts[1].strip());
        StringBuilder text = new StringBuilder();
        for (int j = i + 1; j < lines.length; j++) {
          if (!lines[j].isBlank()) {
            if (text.length() > 0) {
              text.append(' ');
            }
            text.append(lines[j].strip());
          }
        }
        if (!text.isEmpty()) {
          units.add(new TextUnit(text.toString(), new TimeLocation(startMs, endMs), order++));
        }
        break;
      }
    }
    return units;
  }

  private static long toMs(JsonNode node, String field) {
    JsonNode v = node.get(field);
    if (v == null) {
      return 0;
    }
    if (v.isNumber()) {
      return Math.round(v.asDouble() * 1000.0);
    }
    return Long.parseLong(v.asText());
  }

  private static long srtTimestampToMs(String ts) {
    String[] hms = ts.split(":");
    long h = Long.parseLong(hms[0]);
    long m = Long.parseLong(hms[1]);
    String[] secMs = hms[2].split(",");
    long s = Long.parseLong(secMs[0]);
    long ms = secMs.length > 1 ? Long.parseLong(secMs[1]) : 0;
    return ((h * 60 + m) * 60 + s) * 1000 + ms;
  }
}
