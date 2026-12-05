package com.ancorit.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ancorit.core.TextUnit;
import com.ancorit.core.TimeLocation;
import java.util.List;
import org.junit.jupiter.api.Test;

class TimeSeriesBackendTest {

  @Test
  void fromWhisperSegments() throws Exception {
    String json =
        """
        {"segments": [
          {"text": "hello world", "start": 0.0, "end": 1.5},
          {"text": "goodbye", "start": 1.5, "end": 2.5}
        ]}
        """;
    List<TextUnit> units = TimeSeriesBackend.fromWhisper(json);
    assertEquals(2, units.size());
    assertEquals("hello world", units.get(0).text());
    assertEquals(new TimeLocation(0, 1500), units.get(0).location());
    assertEquals(new TimeLocation(1500, 2500), units.get(1).location());
    assertEquals(0, units.get(0).sourceIndex());
    assertEquals(1, units.get(1).sourceIndex());
  }

  @Test
  void fromWhisperWords() throws Exception {
    String json =
        """
        {"segments": [
          {"words": [
            {"word": "hello", "start": 0.0, "end": 0.6},
            {"word": "world", "start": 0.6, "end": 1.2}
          ]}
        ]}
        """;
    List<TextUnit> units = TimeSeriesBackend.fromWhisper(json, TimeSeriesBackend.Level.WORD);
    assertEquals(2, units.size());
    assertEquals("hello", units.get(0).text());
    assertEquals(new TimeLocation(0, 600), units.get(0).location());
    assertEquals(new TimeLocation(600, 1200), units.get(1).location());
  }

  @Test
  void fromSegments() throws Exception {
    String json =
        """
        [{"text": "hello", "start": 0.0, "end": 1.0},
         {"text": "world", "start": 1.0, "end": 2.5}]
        """;
    List<TextUnit> units = TimeSeriesBackend.fromSegments(json);
    assertEquals(2, units.size());
    assertEquals("hello", units.get(0).text());
    assertEquals(new TimeLocation(0, 1000), units.get(0).location());
    assertEquals(new TimeLocation(1000, 2500), units.get(1).location());
  }

  @Test
  void fromSegmentsRoundsToMilliseconds() throws Exception {
    String json = """
        [{"text": "x", "start": 0.65, "end": 1.234}]
        """;
    List<TextUnit> units = TimeSeriesBackend.fromSegments(json);
    assertEquals(new TimeLocation(650, 1234), units.get(0).location());
  }

  @Test
  void fromSegmentsMissingTimesDefaultToZero() throws Exception {
    String json = """
        [{"text": "x"}]
        """;
    List<TextUnit> units = TimeSeriesBackend.fromSegments(json);
    assertEquals(new TimeLocation(0, 0), units.get(0).location());
  }

  @Test
  void fromSrt() {
    String srt =
        """
        1
        00:00:01,000 --> 00:00:03,000
        Hello world

        2
        00:00:03,500 --> 00:00:05,000
        Second subtitle
        with two lines
        """;
    List<TextUnit> units = TimeSeriesBackend.fromSrt(srt);
    assertEquals(2, units.size());
    assertEquals("Hello world", units.get(0).text());
    assertEquals(new TimeLocation(1000, 3000), units.get(0).location());
    assertEquals("Second subtitle with two lines", units.get(1).text());
    assertEquals(new TimeLocation(3500, 5000), units.get(1).location());
  }

  @Test
  void fromSrtParsesHours() {
    String srt = """
        1
        01:02:03,004 --> 02:03:04,005
        x
        """;
    List<TextUnit> units = TimeSeriesBackend.fromSrt(srt);
    long expectedStart = ((1L * 60 + 2) * 60 + 3) * 1000 + 4;
    long expectedEnd = ((2L * 60 + 3) * 60 + 4) * 1000 + 5;
    assertEquals(new TimeLocation(expectedStart, expectedEnd), units.get(0).location());
  }
}
