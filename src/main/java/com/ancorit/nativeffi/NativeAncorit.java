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

  /** Rust 返回结果字符串的最大缓冲（批量 locateMany 结果会超过 1MB）。 */
  private static final long MAX_RESULT_BYTES = 64L * 1024 * 1024;

  private static final MethodHandle ANNOTATE;
  private static final MethodHandle LOCATE;
  private static final MethodHandle LOCATE_MANY;
  private static final MethodHandle LOCATE_WITH_COVERAGE;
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
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_BYTE));
    LOCATE_MANY = linker.downcallHandle(
        lib.find("ancorit_locate_many").orElseThrow(),
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    LOCATE_WITH_COVERAGE = linker.downcallHandle(
        lib.find("ancorit_locate_with_coverage").orElseThrow(),
        FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_BYTE, ValueLayout.JAVA_DOUBLE));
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
        return result.reinterpret(MAX_RESULT_BYTES).getUtf8String(0);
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
   * sub-block precision (enabled by default).
   *
   * @param unitsJson units in the same shape as {@link #annotate}
   * @param context the LLM-extracted verbatim context (disambiguation)
   * @param value   the extracted value to pin-point inside the matched block; empty for block-level
   * @return a JSON array of matches
   */
  public static String locate(String unitsJson, String context, String value) {
    return locate(unitsJson, context, value, true);
  }

  /**
   * Locate {@code context} against generic units, with a {@code value} and an
   * explicit switch for sub-block precision estimation.
   *
   * <p>When {@code precise} is true and {@code value} is non-empty, the returned
   * bbox is the value's precise character-proportional sub-box (if the value
   * spans units, it falls back to block-level). When {@code precise} is false,
   * the block-level bboxes of the units the context covers are returned.
   *
   * @param unitsJson units in the same shape as {@link #annotate}
   * @param context the LLM-extracted verbatim context (disambiguation)
   * @param value   the extracted value to pin-point; empty for block-level
   * @param precise enable sub-block (value-level) bbox estimation
   * @return a JSON array of matches
   */
  public static String locate(String unitsJson, String context, String value, boolean precise) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment units = arena.allocateUtf8String(unitsJson);
      MemorySegment ctx = arena.allocateUtf8String(context);
      MemorySegment val = arena.allocateUtf8String(value);
      byte p = (byte) (precise ? 1 : 0);

      MemorySegment result = (MemorySegment) LOCATE.invokeExact(units, ctx, val, p);
      if (result.address() == 0) {
        throw new IllegalArgumentException("ancorit_locate failed (bad units JSON?)");
      }
      try {
        return result.reinterpret(MAX_RESULT_BYTES).getUtf8String(0);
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
   * Locate with an explicit value-coverage threshold (0.0..1.0).
   *
   * @param valueCoverage minimum fraction of the value's normalized length that
   *     must align before value-level refinement is trusted; lower is more tolerant
   *     of LLM rewrites (e.g. 0.5), higher is stricter (e.g. 0.8 for bbox estimation)
   */
  public static String locate(
      String unitsJson, String context, String value, boolean precise, double valueCoverage) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment units = arena.allocateUtf8String(unitsJson);
      MemorySegment ctx = arena.allocateUtf8String(context);
      MemorySegment val = arena.allocateUtf8String(value);
      byte p = (byte) (precise ? 1 : 0);

      MemorySegment result =
          (MemorySegment) LOCATE_WITH_COVERAGE.invokeExact(units, ctx, val, p, valueCoverage);
      if (result.address() == 0) {
        throw new IllegalArgumentException("ancorit_locate_with_coverage failed (bad units JSON?)");
      }
      try {
        return result.reinterpret(MAX_RESULT_BYTES).getUtf8String(0);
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
        return result.reinterpret(MAX_RESULT_BYTES).getUtf8String(0);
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
          {"text":"张三","bbox":{"x":58.0,"y":72.0,"width":79.0,"height":38.0}},
          {"text":"现居地：广州市 电话：13800138000","bbox":{"x":52.0,"y":120.0,"width":366.0,"height":45.0}}
        ]}}]}""";
    String adapted = com.ancorit.ocr.PaddleOcr.toUnitsJson(paddleJson);

    // block-level: context only
    System.out.println("block: " + locate(adapted, "广州市"));
    // value-level: context disambiguates, value pin-points inside the block
    System.out.println("value: " + locate(adapted, "现居地：广州市 电话：13800138000", "广州市"));
    // batch: [{context, value}, ...]
    System.out.println("batch: " + locateMany(adapted, """
        [
          {"context":"张三","value":"张三"},
          {"context":"现居地：广州市 电话：13800138000","value":"电话"}
        ]"""));
  }
}
