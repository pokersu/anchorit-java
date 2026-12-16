package com.ancorit.backend;

import com.ancorit.core.TextUnit;
import com.ancorit.core.TimeLocation;
import com.fasterxml.jackson.databind.JsonNode;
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

  private TimeSeriesBackend() {}

  /** Generic timed segments: {@code [{"text","start","end"}]}, times in seconds. */
  public static List<TextUnit> fromSegments(String json) throws IOException {
    JsonNode root = BackendJson.readRoot(json);
    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    if (root != null && root.isArray()) {
      for (JsonNode item : root) {
        String text = BackendJson.str(item, "text", "");
        if (text.isEmpty()) {
          continue;
        }
        long startMs = toMs(BackendJson.field(item, "start"));
        long endMs = toMs(BackendJson.field(item, "end"));
        units.add(new TextUnit(text, new TimeLocation(startMs, endMs), order++));
      }
    }
    return units;
  }

  /** Whisper-style STT JSON, at segment granularity by default. */
  public static List<TextUnit> fromWhisper(String json) throws IOException {
    return fromWhisperLevel(json, false);
  }

  /** Whisper-style STT JSON; {@code wordLevel=true} extracts per-word units. */
  public static List<TextUnit> fromWhisperLevel(String json, boolean wordLevel) throws IOException {
    JsonNode root = BackendJson.readRoot(json);
    List<TextUnit> units = new ArrayList<>();
    int order = 0;

    JsonNode segmentsNode = BackendJson.field(root, "segments");
    if (segmentsNode != null && segmentsNode.isArray()) {
      for (JsonNode segment : segmentsNode) {
        if (!wordLevel) {
          String text = BackendJson.str(segment, "text", "");
          if (text.isEmpty()) {
            continue;
          }
          units.add(
              new TextUnit(
                  text,
                  new TimeLocation(
                      toMs(BackendJson.field(segment, "start")),
                      toMs(BackendJson.field(segment, "end"))),
                  order++));
        } else {
          JsonNode wordsNode = BackendJson.field(segment, "words");
          if (wordsNode == null || !wordsNode.isArray()) {
            continue;
          }
          for (JsonNode word : wordsNode) {
            String text = BackendJson.str(word, "word", "");
            if (text.isEmpty()) {
              continue;
            }
            units.add(
                new TextUnit(
                    text,
                    new TimeLocation(
                        toMs(BackendJson.field(word, "start")),
                        toMs(BackendJson.field(word, "end"))),
                    order++));
          }
        }
      }
    }
    return units;
  }

  /** SubRip (.srt) subtitles: {@code HH:MM:SS,mmm --> HH:MM:SS,mmm}. */
  public static List<TextUnit> fromSrt(String srt) {
    List<TextUnit> units = new ArrayList<>();
    int order = 0;
    for (String block : srt.split("\n\n", -1)) {
      List<String> lines = RustCompat.lines(block);
      for (int i = 0; i < lines.size(); i++) {
        if (!lines.get(i).contains("-->")) {
          continue;
        }
        String[] parts = lines.get(i).split("-->", -1);
        if (parts.length < 2) {
          continue;
        }
        long startMs = srtTimestampToMs(RustCompat.trim(parts[0]));
        long endMs = srtTimestampToMs(RustCompat.trim(parts[1]));
        StringBuilder text = new StringBuilder();
        for (int j = i + 1; j < lines.size(); j++) {
          String t = RustCompat.trim(lines.get(j));
          if (!t.isEmpty()) {
            if (!text.isEmpty()) {
              text.append(' ');
            }
            text.append(t);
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

  /** Mirrors Rust {@code to_ms}: Number * 1000 rounded (ties away), String parsed as i64, else 0. */
  private static long toMs(JsonNode v) {
    if (v == null || v.isNull() || v.isMissingNode()) {
      return 0L;
    }
    if (v.isNumber()) {
      return RustCompat.roundToLong(v.doubleValue() * 1000.0);
    }
    if (v.isTextual()) {
      return RustCompat.parseLong(v.textValue(), 0L);
    }
    return 0L;
  }

  private static long srtTimestampToMs(String ts) {
    String t = RustCompat.trim(ts);
    String[] hms = t.split(":", -1);
    long h = RustCompat.parseLong(hms[0], 0L);
    long m = RustCompat.parseLong(hms[1], 0L);
    String[] secMs = hms[2].split(",", -1);
    long s = RustCompat.parseLong(secMs[0], 0L);
    long ms = secMs.length > 1 ? RustCompat.parseLong(secMs[1], 0L) : 0L;
    return ((h * 60 + m) * 60 + s) * 1000 + ms;
  }
}
