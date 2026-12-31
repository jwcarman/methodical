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
package org.jwcarman.methodical.schema;

import java.math.BigDecimal;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Small helpers for reading and widening schema nodes. */
final class SchemaNodes {

  private static final String TYPE = "type";
  private static final String NULL = "null";
  private static final String ALL_OF = "allOf";
  private static final String ANY_OF = "anyOf";
  private static final String MINIMUM = "minimum";
  private static final String MAXIMUM = "maximum";
  private static final String EXCLUSIVE_MINIMUM = "exclusiveMinimum";
  private static final String EXCLUSIVE_MAXIMUM = "exclusiveMaximum";

  private static final String FORMAT = "format";

  /** Those of the types whose format the mapper can be told to change. */
  private static final List<String> FORMATS = List.of("date", "date-time", "time", "uuid");

  /** The keywords after which a schema's own {@code type} cannot simply be widened to null. */
  private static final List<String> CONSTRAINING =
      List.of("$ref", ALL_OF, ANY_OF, "oneOf", "enum", "const");

  /** The keywords that describe a value rather than constrain it. */
  private static final List<String> ANNOTATIONS =
      List.of("title", "description", "default", "examples");

  private SchemaNodes() {}

  /**
   * The schema's {@code type} besides {@code "null"}, or {@code null} when it states none or
   * several.
   */
  static String typeOf(ObjectNode schema) {
    JsonNode type = schema.path(TYPE);
    if (type.isString()) {
      return type.asString();
    }
    List<String> types =
        type.valueStream().map(JsonNode::asString).filter(t -> !NULL.equals(t)).toList();
    return types.size() == 1 ? types.getFirst() : null;
  }

  /**
   * The schema of the value itself, where {@code schema} is {@code anyOf} it and {@code null}; else
   * {@code schema}.
   */
  static ObjectNode besidesNull(ObjectNode schema) {
    List<JsonNode> options = schema.path(ANY_OF).valueStream().toList();
    List<JsonNode> values =
        options.stream().filter(o -> !NULL.equals(o.path(TYPE).asString(""))).toList();
    boolean orNull = options.size() == 2 && values.size() == 1;
    return orNull && values.getFirst() instanceof ObjectNode value ? value : schema;
  }

  /**
   * Has {@code schema} refuse {@code null}: the reverse of {@link #orNull}, in place. One that says
   * nothing of its type is given {@code "not": {"type": "null"}}.
   */
  static void refuseNull(ObjectNode schema) {
    ObjectNode value = besidesNull(schema);
    if (value != schema) {
      schema.remove(ANY_OF);
      value.forEachEntry(schema::putIfAbsent);
    } else if (schema.path(TYPE).isArray()) {
      List<JsonNode> types =
          schema.path(TYPE).valueStream().filter(type -> !NULL.equals(type.asString())).toList();
      schema.set(TYPE, types.size() == 1 ? types.getFirst() : schema.arrayNode().addAll(types));
    } else if (!schema.has(TYPE) && CONSTRAINING.stream().noneMatch(schema::has)) {
      schema.putObject("not").put(TYPE, NULL);
    }
  }

  /**
   * Removes the {@code format} that {@code schema}'s type gives it, and its items' and map values',
   * where the mapper uses another.
   */
  static void dropFormats(JsonNode schema) {
    if (schema instanceof ObjectNode object) {
      ObjectNode value = besidesNull(object);
      if (FORMATS.contains(value.path(FORMAT).asString(""))) {
        value.remove(FORMAT);
      }
      value.path(ALL_OF).forEach(SchemaNodes::dropFormats);
      dropFormats(value.path("items"));
      dropFormats(value.path("additionalProperties"));
    }
  }

  /** {@code anyOf} {@code value} and {@code null}, whatever {@code value} is yet to hold. */
  static ObjectNode anyOfNull(ObjectNode value) {
    ObjectNode schema = value.objectNode();
    schema.putArray(ANY_OF).add(value).addObject().put(TYPE, NULL);
    return schema;
  }

  /** Writes a lower bound, or keeps the tighter one the schema has. */
  static void atLeast(ObjectNode schema, String keyword, BigDecimal value) {
    JsonNode existing = schema.path(keyword);
    schema.put(keyword, existing.isNumber() ? existing.decimalValue().max(value) : value);
  }

  /** Writes an upper bound, or keeps the tighter one the schema has. */
  static void atMost(ObjectNode schema, String keyword, BigDecimal value) {
    JsonNode existing = schema.path(keyword);
    schema.put(keyword, existing.isNumber() ? existing.decimalValue().min(value) : value);
  }

  /** Adds a keyword a schema has once: under {@code allOf} when it has another value of it. */
  static void require(ObjectNode schema, String keyword, JsonNode value) {
    if (!schema.has(keyword)) {
      schema.set(keyword, value);
    }
    boolean required =
        isSame(schema.get(keyword), value)
            || schema.path(ALL_OF).valueStream().anyMatch(all -> isSame(all.path(keyword), value));
    if (!required) {
      ArrayNode all = schema.withArray(ALL_OF);
      all.addObject().set(keyword, value);
    }
  }

  /** Whether a keyword's value is {@code value}: 1.0 is 1. */
  private static boolean isSame(JsonNode existing, JsonNode value) {
    return existing.isNumber()
        ? existing.decimalValue().compareTo(value.decimalValue()) == 0
        : existing.equals(value);
  }

  /**
   * Removes the looser of an inclusive and an exclusive bound on the same side, everywhere in
   * {@code schema}: a {@code @Positive long} needs no {@code minimum} of -2^63.
   */
  static void dropRedundantBounds(JsonNode schema) {
    if (schema instanceof ObjectNode object) {
      dropLooser(object, MINIMUM, EXCLUSIVE_MINIMUM, 1);
      dropLooser(object, MAXIMUM, EXCLUSIVE_MAXIMUM, -1);
    }
    schema.forEach(SchemaNodes::dropRedundantBounds);
  }

  /** {@code tighter} is how a tighter bound compares with a looser one: 1 for a minimum. */
  private static void dropLooser(
      ObjectNode schema, String inclusive, String exclusive, int tighter) {
    JsonNode included = schema.path(inclusive);
    JsonNode excluded = schema.path(exclusive);
    if (included.isNumber() && excluded.isNumber()) {
      int comparison = Integer.signum(included.decimalValue().compareTo(excluded.decimalValue()));
      // Excluding a number is tighter than including it.
      schema.remove(comparison == tighter ? exclusive : inclusive);
    }
  }

  /**
   * {@code schema} admitting {@code null} too: {@code "type": [<t>, "null"]} when it states one
   * type and none of the {@link #CONSTRAINING} keywords; itself when it says nothing of its type
   * (it admits {@code null} already) or lists {@code null}; else {@code anyOf} it and {@code null},
   * with its {@code title}, {@code description} and the like moved up beside {@code anyOf}, where a
   * reader looks for them. Adapted from clew.
   */
  static ObjectNode orNull(ObjectNode schema) {
    JsonNode type = schema.get(TYPE);
    boolean constrained = CONSTRAINING.stream().anyMatch(schema::has);
    if (!constrained) {
      if (type == null) {
        return schema;
      }
      if (type.isString()) {
        schema.putArray(TYPE).add(type.asString()).add(NULL);
        return schema;
      }
      if (type.valueStream().map(JsonNode::asString).anyMatch(NULL::equals)) {
        return schema;
      }
    }
    ObjectNode wrapped = takeAnnotations(schema);
    return wrapped.setAll(anyOfNull(schema));
  }

  /**
   * Runs {@code describe}, which writes keywords into {@code value}, the one in {@code schema} that
   * is not null. What says something of the value is beside {@code anyOf} in {@code schema}: it is
   * in {@code value} meanwhile, in place of what the value's type says there.
   */
  static void describeBesidesNull(ObjectNode schema, ObjectNode value, Runnable describe) {
    ObjectNode ofType = takeAnnotations(value);
    value.setAll(takeAnnotations(schema));
    describe.run();
    schema.setAll(takeAnnotations(value));
    value.setAll(ofType);
  }

  /** Removes the {@link #ANNOTATIONS} of {@code schema}, and returns them. */
  private static ObjectNode takeAnnotations(ObjectNode schema) {
    ObjectNode taken = schema.objectNode();
    for (String keyword : ANNOTATIONS) {
      JsonNode value = schema.remove(keyword);
      if (value != null) {
        taken.set(keyword, value);
      }
    }
    return taken;
  }
}
