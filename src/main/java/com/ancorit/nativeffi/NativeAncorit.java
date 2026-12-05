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
  private static final MethodHandle FREE;

  static {
    System.load(LIB_PATH);
    Linker linker = Linker.nativeLinker();
    SymbolLookup lib = SymbolLookup.loaderLookup();
    ANNOTATE = linker.downcallHandle(
        lib.find("ancorit_annotate").orElseThrow(),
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

  public static void main(String[] args) {
    String unitsJson = """
        [
          {"text": "hello world", "kind": "time", "start_ms": 0, "end_ms": 1500, "source_index": 0},
          {"text": "goodbye", "kind": "time", "start_ms": 1500, "end_ms": 2500, "source_index": 1}
        ]""";
    System.out.println(annotate("Hello world. Goodbye.", unitsJson));
  }
}
