package com.ancorit.nativeffi;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

/**
 * FFM binding to the Rust core (libanchorit_rs.dylib).
 *
 * <p>JDK 21 note: the Foreign Function &amp; Memory API is preview here, so compile
 * and run with {@code --enable-preview}. On JDK 22+ it is stable.
 *
 * <p>Build the Rust side first: {@code cargo build --release} in anchorit-rs, then
 * point {@link #LIB_PATH} at {@code /Users/pokersu/Projects/ancorit/anchorit-java/libanchorit_rs.dylib}
 * (macOS; {@code .so} on Linux, {@code .dll} on Windows).
 */
public final class NativeAncorit {

  private static final String LIB_PATH = "/Users/pokersu/Projects/ancorit/anchorit-java/libanchorit_rs.dylib";

  private static final MethodHandle ANNOTATE;
  private static final MethodHandle LOCATE;
  private static final MethodHandle FREE;

  static {
    System.load(LIB_PATH);
    Linker linker = Linker.nativeLinker();
    SymbolLookup lib = SymbolLookup.loaderLookup();
    ANNOTATE = linker.downcallHandle(
        lib.find("ancorit_annotate").orElseThrow(),
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    LOCATE = linker.downcallHandle(
        lib.find("ancorit_locate").orElseThrow(),
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    FREE = linker.downcallHandle(
        lib.find("ancorit_free").orElseThrow(),
        FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
  }

  private NativeAncorit() {}

  /** Align {@code unitsJson} onto {@code markdown}; returns the annotated Markdown. */
  public static String annotate(String markdown, String unitsJson) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment md = arena.allocateUtf8String(markdown);
      MemorySegment units = arena.allocateUtf8String(unitsJson);

      MemorySegment result = (MemorySegment) ANNOTATE.invokeExact(md, units);
      if (result.address() == 0) {
        throw new IllegalArgumentException("ancorit_annotate failed (bad units JSON?)");
      }
      try {
        return result.reinterpret(1024 * 1024).getUtf8String(0);
      } finally {
        FREE.invokeExact(result);
      }
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Throwable t) {
      throw new RuntimeException(t);
    }
  }

  /**
   * Locate {@code context} against generic units and return matching locations.
   *
   * @param unitsJson units in the same shape as {@link #annotate}:
   *     {@code [{"text","kind","source_index", ...kind-specific fields}]}
   * @param context the LLM-extracted verbatim context to locate
   * @return a JSON array of matches, each {@code {"kind","source_index","score","text", ...location fields}}
   */
  public static String locate(String unitsJson, String context) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment units = arena.allocateUtf8String(unitsJson);
      MemorySegment ctx = arena.allocateUtf8String(context);

      MemorySegment result = (MemorySegment) LOCATE.invokeExact(units, ctx);
      if (result.address() == 0) {
        throw new IllegalArgumentException("ancorit_locate failed (bad units JSON or empty context?)");
      }
      try {
        return result.reinterpret(1024 * 1024).getUtf8String(0);
      } finally {
        FREE.invokeExact(result);
      }
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Throwable t) {
      throw new RuntimeException(t);
    }
  }

  public static void main(String[] args) {
    String unitsJson = """
        [
          {"text": "hello world", "kind": "time", "start_ms": 0, "end_ms": 1500, "source_index": 0},
          {"text": "goodbye", "kind": "time", "start_ms": 1500, "end_ms": 2500, "source_index": 1}
        ]""";
    System.out.println(annotate("Hello world. Goodbye.", unitsJson));

    // Full chain: PaddleOCR JSON -> adapter (upper layer) -> generic units -> locate.
    String paddleJson = """
        {"documents":[{"metadata":{"page_number":1,"blocks":[
          {"text":"陈翔","bbox":{"x":58.0,"y":72.0,"width":79.0,"height":38.0}},
          {"text":"现居地：广州市 电话：18665020931","bbox":{"x":52.0,"y":120.0,"width":366.0,"height":45.0}}
        ]}}]}""";
    String adapted = com.ancorit.ocr.PaddleOcr.toUnitsJson(paddleJson);
    System.out.println("units: " + adapted);
    System.out.println(locate(adapted, "广州市"));
  }
}
