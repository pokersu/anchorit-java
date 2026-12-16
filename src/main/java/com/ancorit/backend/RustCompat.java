package com.ancorit.backend;

import java.util.ArrayList;
import java.util.List;

/** Package-private helpers mirroring Rust std string/number/float semantics for backends. */
final class RustCompat {

  private RustCompat() {}

  static boolean isWhitespace(int cp) {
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

  static int utf8Len(int cp) {
    if (cp <= 0x7F) {
      return 1;
    }
    if (cp <= 0x7FF) {
      return 2;
    }
    if (cp <= 0xFFFF) {
      return 3;
    }
    return 4;
  }

  static String trim(String s) {
    int start = trimStartIndex(s);
    int end = trimEndIndex(s, start);
    return s.substring(start, end);
  }

  static String trimStart(String s) {
    return s.substring(trimStartIndex(s));
  }

  private static int trimStartIndex(String s) {
    int i = 0;
    while (i < s.length()) {
      int cp = s.codePointAt(i);
      if (!isWhitespace(cp)) {
        break;
      }
      i += Character.charCount(cp);
    }
    return i;
  }

  private static int trimEndIndex(String s, int start) {
    int end = s.length();
    while (end > start) {
      int cp = s.codePointBefore(end);
      if (!isWhitespace(cp)) {
        break;
      }
      end -= Character.charCount(cp);
    }
    return end;
  }

  static List<String> lines(String s) {
    List<String> lines = new ArrayList<>();
    int n = s.length();
    int start = 0;
    for (int i = 0; i < n; i++) {
      if (s.charAt(i) == '\n') {
        int end = i;
        if (end > start && s.charAt(end - 1) == '\r') {
          end--;
        }
        lines.add(s.substring(start, end));
        start = i + 1;
      }
    }
    if (start < n) {
      lines.add(s.substring(start));
    }
    return lines;
  }

  static double round(double x) {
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

  static long roundToLong(double x) {
    if (Double.isNaN(x)) {
      return 0L;
    }
    double r = round(x);
    if (r >= 9223372036854775808.0) {
      return Long.MAX_VALUE;
    }
    if (r <= -9223372036854775808.0) {
      return Long.MIN_VALUE;
    }
    return (long) r;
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

  static long parseLong(String s, long fallback) {
    if (s == null || s.isEmpty()) {
      return fallback;
    }
    int i = 0;
    int n = s.length();
    if (s.charAt(0) == '+' || s.charAt(0) == '-') {
      i = 1;
    }
    if (i >= n) {
      return fallback;
    }
    for (int j = i; j < n; j++) {
      char c = s.charAt(j);
      if (c < '0' || c > '9') {
        return fallback;
      }
    }
    try {
      return Long.parseLong(s);
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  static Long parseUsize(String s) {
    if (s == null || s.isEmpty()) {
      return null;
    }
    int i = (s.charAt(0) == '+') ? 1 : 0;
    if (i >= s.length()) {
      return null;
    }
    for (int j = i; j < s.length(); j++) {
      char c = s.charAt(j);
      if (c < '0' || c > '9') {
        return null;
      }
    }
    try {
      java.math.BigInteger v = new java.math.BigInteger(s.substring(i));
      java.math.BigInteger max = java.math.BigInteger.valueOf(Long.MAX_VALUE);
      return v.compareTo(max) > 0 ? Long.MAX_VALUE : v.longValue();
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static int stringCompare(String a, String b) {
    int i = 0;
    int j = 0;
    while (i < a.length() && j < b.length()) {
      int ca = a.codePointAt(i);
      int cb = b.codePointAt(j);
      if (ca != cb) {
        return Integer.compare(ca, cb);
      }
      i += Character.charCount(ca);
      j += Character.charCount(cb);
    }
    return Boolean.compare(i < a.length(), j < b.length());
  }
}
