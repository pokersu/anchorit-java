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
  private static final MethodHandle LOCATE_MANY;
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
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    LOCATE_MANY = linker.downcallHandle(
        lib.find("ancorit_locate_many").orElseThrow(),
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
   * Locate {@code context} against generic units (block-level bbox).
   *
   * @param unitsJson units in the same shape as {@link #annotate}:
   *     {@code [{"text","kind","source_index", ...kind-specific fields}]}
   * @param context the LLM-extracted verbatim context to locate
   * @return a JSON array of matches, each {@code {"kind","source_index","score","text", ...location fields}}
   */
  public static String locate(String unitsJson, String context) {
    return locate(unitsJson, context, "");
  }

  /**
   * Locate {@code context} against generic units, with a {@code value} for
   * sub-block precision. When {@code value} is non-empty and the unit is a bbox,
   * each match additionally carries {@code value_top/value_left/value_bottom/value_right}
   * (a character-proportional estimate).
   *
   * @param unitsJson units in the same shape as {@link #annotate}
   * @param context the LLM-extracted verbatim context (disambiguation)
   * @param value   the extracted value to pin-point inside the matched block; empty for block-level
   * @return a JSON array of matches
   */
  public static String locate(String unitsJson, String context, String value) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment units = arena.allocateUtf8String(unitsJson);
      MemorySegment ctx = arena.allocateUtf8String(context);
      MemorySegment val = arena.allocateUtf8String(value);

      MemorySegment result = (MemorySegment) LOCATE.invokeExact(units, ctx, val);
      if (result.address() == 0) {
        throw new IllegalArgumentException("ancorit_locate failed (bad units JSON?)");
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
   * Batch locate: {@code [{"context":"...","value":"..."}]} against generic units.
   *
   * @param unitsJson   units in the same shape as {@link #annotate}
   * @param queriesJson {@code [{"context","value"}]} (value optional)
   * @return {@code [{"context","value","matches":[...]}]}
   */
  public static String locateMany(String unitsJson, String queriesJson) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment units = arena.allocateUtf8String(unitsJson);
      MemorySegment queries = arena.allocateUtf8String(queriesJson);

      MemorySegment result = (MemorySegment) LOCATE_MANY.invokeExact(units, queries);
      if (result.address() == 0) {
        throw new IllegalArgumentException("ancorit_locate_many failed (bad JSON?)");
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

    // block-level: context only
    System.out.println("block: " + locate(adapted, "广州市"));
    // value-level: context disambiguates, value pin-points inside the block
    System.out.println("value: " + locate(adapted, "现居地：广州市 电话：18665020931", "广州市"));
    // batch: [{context, value}, ...]
    System.out.println("batch: " + locateMany(adapted, """
        [
          {"context":"陈翔","value":"陈翔"},
          {"context":"现居地：广州市 电话：18665020931","value":"电话"}
        ]"""));
  }
}
