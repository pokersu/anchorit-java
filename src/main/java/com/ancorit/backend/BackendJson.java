package com.ancorit.backend;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigInteger;

/**
 * serde_json-compatible JSON field accessors.
 *
 * <p>Jackson's convenience accessors coerce values ({@code asInt()} turns
 * {@code "3"} into 3, {@code asText()} turns 3 into {@code "3"}, missing
 * numbers become 0), whereas serde_json's {@code Value::as_i64/as_f64/as_str}
 * only accept the matching JSON type. Backends use these helpers so Java
 * matches the Rust implementation exactly.
 */
final class BackendJson {

  /** Strict reader matching serde_json: rejects empty input and trailing tokens. */
  private static final ObjectMapper MAPPER =
      new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

  private static final BigInteger I64_MIN = BigInteger.valueOf(Long.MIN_VALUE);
  private static final BigInteger I64_MAX = BigInteger.valueOf(Long.MAX_VALUE);

  private BackendJson() {}

  /** Parse a JSON document, throwing on empty input / trailing tokens like serde_json. */
  static JsonNode readRoot(String json) throws IOException {
    JsonNode root = MAPPER.readTree(json);
    if (root == null || root.isMissingNode()) {
      throw new IOException("EOF while parsing a value");
    }
    return root;
  }

  /** Value of an object field, or {@code null} if the parent is not an object or the key is absent. */
  static JsonNode field(JsonNode obj, String name) {
    if (obj == null || !obj.isObject()) {
      return null;
    }
    return obj.get(name);
  }

  /** {@code obj.get(field).and_then(Value::as_str).unwrap_or(default)}. */
  static String str(JsonNode obj, String field, String def) {
    JsonNode v = field(obj, field);
    return v != null && v.isTextual() ? v.textValue() : def;
  }

  /** serde_json {@code Value::as_i64}: only an integral number representable as i64. */
  static Long asI64(JsonNode node) {
    if (node == null || !node.isIntegralNumber()) {
      return null;
    }
    BigInteger bi = node.bigIntegerValue();
    if (bi.compareTo(I64_MIN) < 0 || bi.compareTo(I64_MAX) > 0) {
      return null;
    }
    return bi.longValue();
  }

  /** {@code obj.get(field).and_then(Value::as_i64)}. */
  static Long i64Field(JsonNode obj, String field) {
    return asI64(field(obj, field));
  }

  /** {@code obj.get(field).and_then(Value::as_i64).unwrap_or(def)}. */
  static long i64Or(JsonNode obj, String field, long def) {
    Long v = i64Field(obj, field);
    return v == null ? def : v;
  }

  /** {@code node.and_then(Value::as_f64).unwrap_or(0.0)} (numbers only). */
  static double asF64(JsonNode node) {
    if (node == null || !node.isNumber()) {
      return 0.0;
    }
    return node.doubleValue();
  }

  /** {@code (v as i32)}: truncating low 32 bits of an i64. */
  static int asI32(long v) {
    return (int) v;
  }
}
