/*
 * Copyright © 2026 James Carman
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jwcarman.methodical.jackson2;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.jsonFormatVisitors.JsonArrayFormatVisitor;
import com.fasterxml.jackson.databind.jsonFormatVisitors.JsonBooleanFormatVisitor;
import com.fasterxml.jackson.databind.jsonFormatVisitors.JsonFormatVisitorWrapper;
import com.fasterxml.jackson.databind.jsonFormatVisitors.JsonIntegerFormatVisitor;
import com.fasterxml.jackson.databind.jsonFormatVisitors.JsonMapFormatVisitor;
import com.fasterxml.jackson.databind.jsonFormatVisitors.JsonNumberFormatVisitor;
import com.fasterxml.jackson.databind.jsonFormatVisitors.JsonObjectFormatVisitor;
import com.fasterxml.jackson.databind.jsonFormatVisitors.JsonStringFormatVisitor;

/**
 * The JSON type a parameter is written as, and the one a value was sent as, for {@link
 * org.jwcarman.methodical.ParameterResolutionException#expected()}.
 */
final class JsonTypes {

  private static final String JSON_STRING = "string";
  private static final String JSON_NUMBER = "number";
  private static final String JSON_INTEGER = "integer";
  private static final String JSON_BOOLEAN = "boolean";
  private static final String JSON_ARRAY = "array";
  private static final String JSON_OBJECT = "object";

  private JsonTypes() {}

  /**
   * The JSON type {@code mapper} writes {@code type} as: {@code integer}, {@code number}, {@code
   * string}, {@code boolean}, {@code array} or {@code object}, or {@code null} when the mapper
   * gives no single answer. {@code Optional<T>} gives T's type.
   */
  static String of(ObjectMapper mapper, JavaType type) {
    Shape shape = new Shape();
    try {
      mapper.acceptJsonFormatVisitor(type, shape);
    } catch (JsonMappingException _) {
      return null;
    }
    return shape.type;
  }

  /**
   * What to tell the caller was expected: {@code expected}, unless {@code sent} already has that
   * type, which would mislead ("expected integer" for an integer that is too large).
   */
  static String expected(String expected, JsonNode sent) {
    if (expected == null) {
      return null;
    }
    String actual = of(sent);
    boolean matches =
        expected.equals(actual) || (JSON_NUMBER.equals(expected) && JSON_INTEGER.equals(actual));
    return matches ? null : expected;
  }

  /** The JSON type of {@code node}, as JSON Schema names it. */
  static String of(JsonNode node) {
    return switch (node.getNodeType()) {
      case STRING -> JSON_STRING;
      case BOOLEAN -> JSON_BOOLEAN;
      case ARRAY -> JSON_ARRAY;
      case OBJECT -> JSON_OBJECT;
      case NUMBER -> node.isIntegralNumber() ? JSON_INTEGER : JSON_NUMBER;
      default -> null;
    };
  }

  /** Records the type the format visitor reports. */
  private static final class Shape extends JsonFormatVisitorWrapper.Base {

    private String type;

    @Override
    public JsonObjectFormatVisitor expectObjectFormat(JavaType visited) {
      type = JSON_OBJECT;
      return null;
    }

    @Override
    public JsonMapFormatVisitor expectMapFormat(JavaType visited) {
      expectObjectFormat(visited);
      return null;
    }

    @Override
    public JsonArrayFormatVisitor expectArrayFormat(JavaType visited) {
      type = JSON_ARRAY;
      return null;
    }

    @Override
    public JsonStringFormatVisitor expectStringFormat(JavaType visited) {
      type = JSON_STRING;
      return null;
    }

    @Override
    public JsonNumberFormatVisitor expectNumberFormat(JavaType visited) {
      type = JSON_NUMBER;
      return null;
    }

    @Override
    public JsonIntegerFormatVisitor expectIntegerFormat(JavaType visited) {
      type = JSON_INTEGER;
      return null;
    }

    @Override
    public JsonBooleanFormatVisitor expectBooleanFormat(JavaType visited) {
      type = JSON_BOOLEAN;
      return null;
    }
  }
}
