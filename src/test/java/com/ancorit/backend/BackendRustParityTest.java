package com.ancorit.backend;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ancorit.core.BBoxLocation;
import com.ancorit.core.CellLocation;
import com.ancorit.core.OffsetLocation;
import com.ancorit.core.SelectorLocation;
import com.ancorit.core.TextUnit;
import com.ancorit.core.TimeLocation;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Golden tests pinning each Java backend to the exact output of the
 * corresponding anchorit-rs backend module (values generated from Rust).
 */
class BackendRustParityTest {

  private static void assertUnits(
      List<TextUnit> units,
      String[] texts,
      Object[] locations,
      int[] sourceIndices) {
    assertEquals(texts.length, units.size(), "unit count");
    for (int i = 0; i < texts.length; i++) {
      assertEquals(texts[i], units.get(i).text(), "text[" + i + "]");
      assertEquals(locations[i], units.get(i).location(), "location[" + i + "]");
      assertEquals(sourceIndices[i], units.get(i).sourceIndex(), "sourceIndex[" + i + "]");
    }
  }

  @Test
  void malformedJsonThrowsLikeSerdeJson() {
    assertThrows(IOException.class, () -> SpreadsheetBackend.fromCells(""));
    assertThrows(IOException.class, () -> SpreadsheetBackend.fromCells("[] trailing"));
    assertThrows(IOException.class, () -> TimeSeriesBackend.fromSegments("{"));
    assertThrows(IOException.class, () -> VisualBackend.fromRects("  "));
  }

  @Test
  void plainTextMatchesRustByteOffsets() {
    assertUnits(
        PlainTextBackend.fromLines("你好 世界\n第二行\r\nthird"),
        new String[] {"你好 世界", "第二行", "third"},
        new Object[] {new OffsetLocation(0, 13), new OffsetLocation(14, 23), new OffsetLocation(25, 30)},
        new int[] {0, 1, 2});
    assertUnits(
        PlainTextBackend.fromParagraphs("第一段\n\n第二段\n第三行"),
        new String[] {"第一段", "第二段\n第三行"},
        new Object[] {new OffsetLocation(0, 9), new OffsetLocation(11, 30)},
        new int[] {0, 1});
    assertUnits(
        PlainTextBackend.fromLines("a b\n\t c \t"),
        new String[] {"a b", "c"},
        new Object[] {new OffsetLocation(0, 4), new OffsetLocation(7, 8)},
        new int[] {0, 1});
    assertUnits(
        PlainTextBackend.fromParagraphs(" a\n \n b\r\n \r\n c "),
        new String[] {"a", "b", "c"},
        new Object[] {new OffsetLocation(1, 2), new OffsetLocation(6, 7), new OffsetLocation(13, 14)},
        new int[] {0, 1, 2});
  }

  @Test
  void spreadsheetMatchesRustTypeStrictness() throws Exception {
    assertUnits(
        SpreadsheetBackend.fromCells(
            "[{\"text\":\"x\"},{\"text\":\"  \"},{\"text\":\"y\",\"sheet\":123,\"row\":2.5,\"endRow\":\"3\"}]"),
        new String[] {"x", "  ", "y"},
        new Object[] {
          new CellLocation("Sheet1", 0, 0, 1, 1),
          new CellLocation("Sheet1", 0, 0, 1, 1),
          new CellLocation("Sheet1", 0, 0, 1, 1)
        },
        new int[] {0, 1, 2});
    assertUnits(
        SpreadsheetBackend.fromCells(
            "[{\"text\":123},{\"text\":\"ok\",\"row\":1.0,\"col\":\"2\",\"endRow\":null,\"endCol\":true,\"sheet\":null}]"),
        new String[] {"ok"},
        new Object[] {new CellLocation("Sheet1", 0, 0, 1, 1)},
        new int[] {0});
    assertTrue(SpreadsheetBackend.fromCells("{\"a\":1}").isEmpty());
  }

  @Test
  void timeSeriesMatchesRustParsingAndRounding() throws Exception {
    assertUnits(
        TimeSeriesBackend.fromSegments(
            "[{\"text\":\"x\"},{\"text\":\"\"},{\"text\":\"y\",\"start\":\"1500\",\"end\":\"bad\"},"
                + "{\"text\":\"z\",\"start\":1.5,\"end\":null},{\"text\":\"w\",\"start\":\"1.5\",\"end\":true}]"),
        new String[] {"x", "y", "z", "w"},
        new Object[] {
          new TimeLocation(0, 0),
          new TimeLocation(1500, 0),
          new TimeLocation(1500, 0),
          new TimeLocation(0, 0)
        },
        new int[] {0, 1, 2, 3});
    assertUnits(
        TimeSeriesBackend.fromSegments(
            "[{\"text\":\"x\",\"start\":0.65,\"end\":1.234},"
                + "{\"text\":\"neg\",\"start\":-0.0005,\"end\":-0.0015}]"),
        new String[] {"x", "neg"},
        new Object[] {new TimeLocation(650, 1234), new TimeLocation(-1, -2)},
        new int[] {0, 1});

    // Rust splits subtitle blocks on the literal "\n\n" (so CRLF blank lines
    // stay in one block) and uses str::lines() semantics.
    assertUnits(
        TimeSeriesBackend.fromSrt(
            "1\r\n00:00:01,000 --> 00:00:03,000\r\nHello\r\n\r\n2\r\n"
                + "00:00:03,500 --> 00:00:05,000\r\nWorld"),
        new String[] {"Hello 2 00:00:03,500 --> 00:00:05,000 World"},
        new Object[] {new TimeLocation(1000, 3000)},
        new int[] {0});
    assertUnits(
        TimeSeriesBackend.fromSrt("1\n-1:2:3,4 --> a:b:c\nx"),
        new String[] {"x"},
        new Object[] {new TimeLocation(-3476996, 0)},
        new int[] {0});
    assertTrue(
        TimeSeriesBackend.fromWhisper("{\"segments\":[{\"words\":[]}]}", TimeSeriesBackend.Level.WORD)
            .isEmpty());
  }

  @Test
  void treeBackendMatchesRustPathsAndText() {
    assertUnits(
        TreeBackend.fromHtml("<p>Hello   world\n  foo</p>"),
        new String[] {"Hello   world\n  foo"},
        new Object[] {
          new SelectorLocation(
              "html:nth-of-type(1) > body:nth-of-type(1) > p:nth-of-type(1)")
        },
        new int[] {0});
    assertUnits(
        TreeBackend.fromHtml("<p>a<script>x</script>b</p>"),
        new String[] {"axb"},
        new Object[] {
          new SelectorLocation(
              "html:nth-of-type(1) > body:nth-of-type(1) > p:nth-of-type(1)")
        },
        new int[] {0});
    assertUnits(
        TreeBackend.fromHtml("<p>a<!--comment-->b</p>"),
        new String[] {"ab"},
        new Object[] {
          new SelectorLocation(
              "html:nth-of-type(1) > body:nth-of-type(1) > p:nth-of-type(1)")
        },
        new int[] {0});
    assertUnits(
        TreeBackend.fromHtml("<div id='x'><div><p>P</p></div></div>"),
        new String[] {"P"},
        new Object[] {new SelectorLocation("#x > div:nth-of-type(1) > p:nth-of-type(1)")},
        new int[] {0});
    assertUnits(
        TreeBackend.fromXml("<ROOT><Item>One</Item></ROOT>"),
        new String[] {"One"},
        new Object[] {new SelectorLocation("/html[1]/body[1]/root[1]/item[1]")},
        new int[] {0});
    assertUnits(
        TreeBackend.fromXml("<root><a attr='1'> x </a><a/> <a>y</a></root>"),
        new String[] {"x", "y"},
        new Object[] {
          new SelectorLocation("/html[1]/body[1]/root[1]/a[1]"),
          new SelectorLocation("/html[1]/body[1]/root[1]/a[3]")
        },
        new int[] {0, 1});
  }

  @Test
  void visualBackendMatchesRustRoundingAndSelection() throws Exception {
    assertUnits(
        VisualBackend.fromRects(
            "[{\"text\":\"a\",\"rect\":[0.5,1.5,-0.5,-1.5]},"
                + "{\"text\":\"b\",\"rect\":[2.5,-2.5,3.5,-3.5]}]"),
        new String[] {"a", "b"},
        new Object[] {
          new BBoxLocation(1, 2, -1, -2),
          new BBoxLocation(3, -3, 4, -4)
        },
        new int[] {0, 0});
    assertUnits(
        VisualBackend.fromRects(
            "[{\"text\":\"hi\",\"page\":2,\"rect\":[0.2,0.1,0.4,0.3]},"
                + "{\"text\":\"bad\",\"page\":0,\"rect\":[1,2,3]},"
                + "{\"text\":\"  \",\"page\":0,\"rect\":[1,2,3,4]},"
                + "{\"text\":\"\",\"page\":0,\"rect\":[1,2,3,4]},"
                + "{\"text\":\"num\",\"page\":\"5\",\"rect\":[\"0.5\",1.5,2.5,3.5]}]"),
        new String[] {"hi", "  ", "num"},
        new Object[] {
          new BBoxLocation(0, 0, 0, 0),
          new BBoxLocation(1, 2, 3, 4),
          new BBoxLocation(0, 2, 3, 4)
        },
        new int[] {2, 0, 0});
    assertArrayEquals(
        new Object[] {
          new BBoxLocation(52, 120, 68, 880),
          new BBoxLocation(100, 200, 300, 400),
          new BBoxLocation(-1, -2, 3, 4)
        },
        new Object[] {
          VisualBackend.makeBBox(List.of(120.0, 52.0, 760.0, 16.0), "ltwh", 1.0),
          VisualBackend.makeBBox(List.of(0.2, 0.1, 0.4, 0.3), "ltrb", 1000.0),
          VisualBackend.makeBBox(List.of(-0.5, -1.5, 2.5, 3.5), "tlbr", 1.0)
        });
  }

  @Test
  void documentAiMatchesRustByteSlicingAndFallback() throws Exception {
    String json =
        "{\"text\":\"你好世界abcdef\",\"pages\":[{\"pageNumber\":2,\"blocks\":[{\"paragraphs\":[{\"lines\":["
            + "{\"layout\":{\"boundingPoly\":{\"normalizedVertices\":[{\"x\":0.5,\"y\":1.25},{\"x\":2.5,\"y\":-1.25},{\"x\":1,\"y\":2}]},"
            + "\"textAnchor\":{\"textSegments\":[{\"startIndex\":\"0\",\"endIndex\":\"12\"}]}}},"
            + "{\"layout\":{\"boundingPoly\":{\"normalizedVertices\":[{\"x\":0.1,\"y\":0.2}]},"
            + "\"textAnchor\":{\"textSegments\":[{\"startIndex\":\"0\",\"endIndex\":\"4\"}]}},\"text\":\"fallback-no\"},"
            + "{\"layout\":{\"boundingPoly\":{\"normalizedVertices\":[{\"x\":0.1,\"y\":0.2}]}},\"text\":\"fallback-line\"},"
            + "{\"layout\":{\"boundingPoly\":{\"normalizedVertices\":[{\"x\":0.1,\"y\":0.2}]},"
            + "\"textAnchor\":{\"textSegments\":[]}},\"text\":\"fallback-empty-segs\"},"
            + "{\"layout\":{\"boundingPoly\":{\"normalizedVertices\":[{\"x\":0.1,\"y\":0.2}]},"
            + "\"textAnchor\":{\"textSegments\":[{\"startIndex\":0,\"endIndex\":\"5\"}]}},\"text\":\"fallback-num-index\"}"
            + "]}]}]}]}";
    assertUnits(
        VisualBackend.fromGoogleDocumentAi(json),
        new String[] {"你好世界", "fallback-line"},
        new Object[] {new BBoxLocation(-1250, 500, 2000, 2500), new BBoxLocation(200, 100, 200, 100)},
        new int[] {1, 1});
    assertTrue(VisualBackend.fromGoogleDocumentAi("[]").isEmpty());
  }
}
