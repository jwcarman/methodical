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

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Finds the annotations on a parameter and inside its type, such as {@code List<@Size(max = 4)
 * String>}, and where in its schema each value is described: the elements of a collection in {@code
 * items}, the values of a map in {@code additionalProperties} and its text keys in {@code
 * propertyNames}, and what an {@code Optional} holds in the schema itself. These are the places
 * Jakarta Validation validates; an annotation anywhere else (an array's elements, a wildcard's
 * bound, a supertype's arguments) is not read.
 */
final class TypeArguments {

  private static final String TYPE = "type";
  private static final String REF = "$ref";
  private static final String DEFS_PREFIX = "#/$defs/";

  private final ObjectNode defs;
  private final BiConsumer<AnnotatedElement, ObjectNode> keywords;
  private final Set<String> copied = new HashSet<>();

  /**
   * Creates a walk of the schemas that share {@code defs}.
   *
   * @param defs the shared definitions
   * @param keywords writes an element's own keywords into the schema of the value it declares
   */
  TypeArguments(ObjectNode defs, BiConsumer<AnnotatedElement, ObjectNode> keywords) {
    this.defs = defs;
    this.keywords = keywords;
  }

  /** Writes the keywords of {@code parameter} and of each type inside its type. */
  void describe(Parameter parameter, ObjectNode schema) {
    describe(parameter, parameter.getAnnotatedType(), schema);
  }

  /** Removes each shared definition that every use in {@code schema} now has a copy of. */
  void removeUnshared(ObjectNode schema) {
    copied.removeAll(schema.findValuesAsString(REF));
    copied.removeAll(defs.findValuesAsString(REF));
    copied.forEach(reference -> defs.remove(reference.replace(DEFS_PREFIX, "")));
  }

  private void describe(AnnotatedElement element, AnnotatedType type, ObjectNode schema) {
    String reference = schema.path(REF).asString("");
    JsonNode shared = defs.path(reference.replace(DEFS_PREFIX, ""));
    if (shared instanceof ObjectNode definition && Map.class.isAssignableFrom(rawType(type))) {
      // Keywords for this use alone can't go in the shared definition, so it gets a copy.
      ObjectNode own = definition.deepCopy();
      describeValue(element, type, own);
      if (!own.equals(definition)) {
        copied.add(reference);
        schema.remove(REF);
        schema.setAll(own);
      }
    } else {
      describeValue(element, type, schema);
    }
  }

  private void describeValue(AnnotatedElement element, AnnotatedType type, ObjectNode schema) {
    keywords.accept(element, schema);
    if (type instanceof AnnotatedParameterizedType parameterized) {
      describe(argument(parameterized, Optional.class, 0), schema);
      describe(argument(parameterized, Collection.class, 0), schema.get("items"));
      describeKeys(argument(parameterized, Map.class, 0), schema);
      describe(argument(parameterized, Map.class, 1), schema.get("additionalProperties"));
    }
  }

  private void describe(Optional<AnnotatedType> argument, JsonNode schema) {
    if (schema instanceof ObjectNode value) {
      argument.ifPresent(type -> describe(type, type, value));
    }
  }

  /** A property name is always text, so only text keys can be described. */
  private void describeKeys(Optional<AnnotatedType> argument, ObjectNode schema) {
    argument
        .filter(key -> key.getType() == String.class)
        .ifPresent(key -> {
          ObjectNode names = schema.objectNode().put(TYPE, "string");
          keywords.accept(key, names);
          names.remove(TYPE);
          if (!names.isEmpty()) {
            schema.set("propertyNames", names);
          }
        });
  }

  /**
   * The argument of {@code type} that is {@code container}'s at {@code index}, by what it means and
   * not its position: {@code class ByValue<V, K> extends HashMap<K, V>} has its keys second. Empty
   * when {@code type} is not a {@code container}, or fixes that argument itself.
   */
  private static Optional<AnnotatedType> argument(
      AnnotatedParameterizedType type, Class<?> container, int index) {
    Class<?> raw = rawType(type);
    TypeVariable<?>[] variables = raw.getTypeParameters();
    TypeRef<?>[] own = Arrays.stream(variables).map(TypeRef::of).toArray(TypeRef<?>[]::new);
    return TypeRef.parameterized(raw, own)
        .typeArgument(container, index)
        .map(argument -> Arrays.asList(variables).indexOf(argument.type()))
        .filter(position -> position >= 0)
        .map(position -> type.getAnnotatedActualTypeArguments()[position]);
  }

  private static Class<?> rawType(AnnotatedType annotated) {
    Type type = annotated.getType();
    Type raw = type instanceof ParameterizedType parameterized ? parameterized.getRawType() : type;
    return raw instanceof Class<?> declared ? declared : Object.class;
  }
}
