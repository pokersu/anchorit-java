package com.ancorit.nativeffi;

import com.ancorit.Ancorit;
import com.ancorit.core.Locator;
import com.ancorit.core.TextUnit;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.List;

/**
 * FFM binding to the Rust core (libanchorit_rs.dylib), with a pure-Java
 * fallback so the whole API works even when the native library is absent.
 *
 * <p>If the dylib cannot be loaded (missing file, wrong platform, or
 * {@code -Dancorit.native.disabled=true}), every method transparently calls the
 * pure-Java implementation ({@link Locator} / {@link Ancorit}) which is kept
 * 1:1 aligned with anchorit-rs.
 *
 * <p>JDK 21 note: the Foreign Function &amp; Memory API is preview here, so compile
 * and run with {@code --enable-preview}. On JDK 22+ it is stable.
 */
public final class NativeAncorit {

  /** Overridable with {@code -Dancorit.native.lib=...}; defaults to the working directory. */
  private static final String DEFAULT_LIB_PATH =
      java.nio.file.Path.of(System.getProperty("user.dir"), "libanchorit_rs.dylib")
          .toAbsolutePath()
          .toString();

  /** Result C string is NUL-terminated; reinterpret as an effectively unbounded segment. */
  private static final long MAX_RESULT_BYTES = Long.MAX_VALUE;

  /** When true every call uses the pure-Java path even if the dylib is loaded. */
  private static volatile boolean forceJava = false;

  private static final boolean NATIVE_AVAILABLE;
  private static final MethodHandle ANNOTATE;
  private static final MethodHandle LOCATE;
  private static final MethodHandle LOCATE_MANY;
  private static final MethodHandle LOCATE_WITH_COVERAGE;
  private static final MethodHandle FREE;

  static {
    boolean nativeOk = !Boolean.getBoolean("ancorit.native.disabled");
    MethodHandle annotate = null;
    MethodHandle locate = null;
    MethodHandle locateMany = null;
    MethodHandle locateWithCoverage = null;
    MethodHandle free = null;

    if (nativeOk) {
      try {
        String libPath = System.getProperty("ancorit.native.lib", DEFAULT_LIB_PATH);
        System.load(libPath);
        Linker linker = Linker.nativeLinker();
        SymbolLookup lib = SymbolLookup.loaderLookup();
        annotate =
            linker.downcallHandle(
                lib.find("ancorit_annotate").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        locate =
            linker.downcallHandle(
                lib.find("ancorit_locate").orElseThrow(),
                FunctionDescriptor.of(
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_BYTE,
                    ValueLayout.JAVA_BYTE));
        locateMany =
            linker.downcallHandle(
                lib.find("ancorit_locate_many").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        locateWithCoverage =
            linker.downcallHandle(
                lib.find("ancorit_locate_with_coverage").orElseThrow(),
                FunctionDescriptor.of(
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_BYTE,
                    ValueLayout.JAVA_DOUBLE,
                    ValueLayout.JAVA_BYTE));
        free =
            linker.downcallHandle(
                lib.find("ancorit_free").orElseThrow(),
                FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
      } catch (Throwable t) {
        // Fall back to the pure-Java implementation below.
        annotate = null;
        locate = null;
        locateMany = null;
        locateWithCoverage = null;
        free = null;
      }
    }

    NATIVE_AVAILABLE = annotate != null;
    ANNOTATE = annotate;
    LOCATE = locate;
    LOCATE_MANY = locateMany;
    LOCATE_WITH_COVERAGE = locateWithCoverage;
    FREE = free;
  }

  private NativeAncorit() {}

  /** True when the native Rust library was loaded; false means the pure-Java path is used. */
  public static boolean isNativeAvailable() {
    return NATIVE_AVAILABLE;
  }

  /**
   * Explicitly select the implementation used by this class: {@code true} uses
   * the Rust dynamic library when available (falling back to pure Java if it
   * was not loaded), {@code false} forces the pure-Java implementation.
   */
  public static void setUseNative(boolean useNative) {
    forceJava = !useNative;
  }

  /** True when calls currently go through the Rust library (loaded and not forced to Java). */
  public static boolean isUsingNative() {
    return NATIVE_AVAILABLE && !forceJava;
  }

  /** Align {@code unitsJson} onto {@code markdown}; returns the annotated Markdown. */
  public static String annotate(String markdown, String unitsJson) {
    if (!isUsingNative()) {
      return javaAnnotate(markdown, unitsJson);
    }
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
    return locate(unitsJson, context, value, precise, true);
  }

  /**
   * Like {@link #locate(String, String, String, boolean)}, with an explicit
   * {@code fallbackToContext}: when the value is uncertain (below coverage
   * threshold / no hit), {@code true} falls back to the block-level context
   * result; {@code false} returns an empty JSON array.
   */
  public static String locate(
      String unitsJson, String context, String value, boolean precise, boolean fallbackToContext) {
    if (!isUsingNative()) {
      return javaLocate(
          unitsJson, context, value, precise, Locator.DEFAULT_VALUE_COVERAGE, fallbackToContext);
    }
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment units = arena.allocateUtf8String(unitsJson);
      MemorySegment ctx = arena.allocateUtf8String(context);
      MemorySegment val = arena.allocateUtf8String(value);
      byte p = (byte) (precise ? 1 : 0);
      byte f = (byte) (fallbackToContext ? 1 : 0);

      MemorySegment result = (MemorySegment) LOCATE.invokeExact(units, ctx, val, p, f);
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
    return locate(unitsJson, context, value, precise, valueCoverage, true);
  }

  /**
   * Locate with an explicit value-coverage threshold and fallback switch.
   *
   * @param fallbackToContext when the value is uncertain, {@code true} falls back
   *     to the block-level context result; {@code false} returns an empty JSON array
   */
  public static String locate(
      String unitsJson,
      String context,
      String value,
      boolean precise,
      double valueCoverage,
      boolean fallbackToContext) {
    if (!isUsingNative()) {
      return javaLocate(unitsJson, context, value, precise, valueCoverage, fallbackToContext);
    }
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment units = arena.allocateUtf8String(unitsJson);
      MemorySegment ctx = arena.allocateUtf8String(context);
      MemorySegment val = arena.allocateUtf8String(value);
      byte p = (byte) (precise ? 1 : 0);
      byte f = (byte) (fallbackToContext ? 1 : 0);

      MemorySegment result =
          (MemorySegment) LOCATE_WITH_COVERAGE.invokeExact(units, ctx, val, p, valueCoverage, f);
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
    if (!isUsingNative()) {
      return Locator.locateMany(cstr(unitsJson), cstr(queriesJson));
    }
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

  // ---------------------------------------------------------------------
  // Pure-Java fallback (same responses as the FFI entry points)
  // ---------------------------------------------------------------------

  /** Rust FFI receives NUL-terminated C strings, so inputs are truncated at the first NUL. */
  private static String cstr(String s) {
    int nul = s.indexOf('\0');
    return nul < 0 ? s : s.substring(0, nul);
  }

  private static String jsonString(String s) {
    StringBuilder out = new StringBuilder(s.length() + 2);
    out.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\b' -> out.append("\\b");
        case '\f' -> out.append("\\f");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20) {
            out.append("\\u00");
            out.append(Character.forDigit((c >> 4) & 0xF, 16));
            out.append(Character.forDigit(c & 0xF, 16));
          } else {
            out.append(c);
          }
        }
      }
    }
    out.append('"');
    return out.toString();
  }

  private static String javaAnnotate(String markdown, String unitsJson) {
    markdown = cstr(markdown);
    unitsJson = cstr(unitsJson);
    List<TextUnit> units;
    try {
      units = Locator.parseUnits(unitsJson);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("ancorit_annotate failed (bad units JSON?)", e);
    }
    String annotated = Ancorit.annotate(markdown, units);
    // FFI returns a JSON-encoded string (serde_json::to_string of the Markdown).
    return jsonString(annotated);
  }

  private static String javaLocate(
      String unitsJson,
      String context,
      String value,
      boolean precise,
      double valueCoverage,
      boolean fallbackToContext) {
    unitsJson = cstr(unitsJson);
    context = cstr(context);
    value = cstr(value);
    List<TextUnit> units;
    try {
      units = Locator.parseUnits(unitsJson);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("ancorit_locate failed (bad units JSON?)", e);
    }
    if (units.isEmpty()) {
      // FFI returns null for an empty units array.
      throw new IllegalArgumentException("ancorit_locate failed (bad units JSON?)");
    }
    return Locator.locate(unitsJson, context, value, precise, valueCoverage, fallbackToContext);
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
    System.out.println("block: " + locate(adapted, "广州市", "", false));
    // value-level: context disambiguates, value pin-points inside the block
    System.out.println("value: " + locate(adapted, "现居地：广州市 电话：13800138000", "广州市", true));
    // batch: [{context, value}, ...]
    System.out.println("batch: " + locateMany(adapted, """
        [
          {"context":"张三","value":"张三"},
          {"context":"现居地：广州市 电话：13800138000","value":"电话"}
        ]"""));
  }
}
