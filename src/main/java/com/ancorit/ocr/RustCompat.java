package com.ancorit.ocr;

/** Package-private Rust-compatible string/float helpers for OCR adapters. */
final class RustCompat {

  private RustCompat() {}

  static String trim(String s) {
    int start = 0;
    while (start < s.length()) {
      int cp = s.codePointAt(start);
      if (!isWhitespace(cp)) {
        break;
      }
      start += Character.charCount(cp);
    }
    int end = s.length();
    while (end > start) {
      int cp = s.codePointBefore(end);
      if (!isWhitespace(cp)) {
        break;
      }
      end -= Character.charCount(cp);
    }
    return s.substring(start, end);
  }

  private static boolean isWhitespace(int cp) {
    return (cp >= 0x09 && cp <= 0x0D)
        || cp == 0x20
        || cp == 0x85
        || cp == 0xA0
        || cp == 0x1680
        || (cp >= 0x2000 && cp <= 0x200A)
        || cp == 0x2028
        || cp == 0x2029
        || cp == 0x202F
        || cp == 0x205F
        || cp == 0x3000;
  }

  static int roundToInt(double x) {
    if (Double.isNaN(x)) {
      return 0;
    }
    double r = round(x);
    if (r >= 2147483648.0) {
      return Integer.MAX_VALUE;
    }
    if (r <= -2147483648.0) {
      return Integer.MIN_VALUE;
    }
    return (int) r;
  }

  private static double round(double x) {
    if (Double.isNaN(x) || Double.isInfinite(x) || x == 0.0) {
      return x;
    }
    if (x > 0) {
      double f = Math.floor(x);
      return (x - f >= 0.5) ? f + 1.0 : f;
    }
    double c = Math.ceil(x);
    return (c - x >= 0.5) ? c - 1.0 : c;
  }
}
