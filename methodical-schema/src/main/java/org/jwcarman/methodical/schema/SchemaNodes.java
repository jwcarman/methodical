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

import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Small helpers for reading and widening schema nodes. */
final class SchemaNodes {

  private static final String TYPE = "type";
  private static final String NULL = "null";

  /** The keywords after which a schema's own {@code type} cannot simply be widened to null. */
  private static final List<String> CONSTRAINING =
      List.of("$ref", "allOf", "anyOf", "oneOf", "enum", "const");

  /** The keywords that describe a value rather than constrain it. */
  private static final List<String> ANNOTATIONS = List.of("title", "description");

  private SchemaNodes() {}

  /** The schema's single {@code type}, or {@code null} when it states none or several. */
  static String typeOf(ObjectNode schema) {
    JsonNode type = schema.get(TYPE);
    return type != null && type.isString() ? type.asString() : null;
  }

  /**
   * {@code schema} admitting {@code null} too: {@code "type": [<t>, "null"]} when it states one
   * type and none of the {@link #CONSTRAINING} keywords; itself when it says nothing of its type
   * (it admits {@code null} already) or lists {@code null}; else {@code anyOf} it and {@code null},
   * with its {@code title} and {@code description} moved up beside {@code anyOf}, where a reader
   * looks for them. Adapted from clew.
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
    ObjectNode wrapped = schema.objectNode();
    for (String keyword : ANNOTATIONS) {
      JsonNode value = schema.remove(keyword);
      if (value != null) {
        wrapped.set(keyword, value);
      }
    }
    ArrayNode anyOf = wrapped.putArray("anyOf");
    anyOf.add(schema);
    anyOf.addObject().put(TYPE, NULL);
    return wrapped;
  }
}
