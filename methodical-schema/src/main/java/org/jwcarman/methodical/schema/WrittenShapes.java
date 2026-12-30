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

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonRawValue;
import com.github.victools.jsonschema.generator.SchemaKeyword;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.jsonFormatVisitors.JsonFormatVisitorWrapper;
import tools.jackson.databind.jsonFormatVisitors.JsonObjectFormatVisitor;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.ser.std.ToStringSerializer;

/**
 * What the mapper writes for the properties of a type that have a serializer or a shape of their
 * own, which their types don't tell.
 *
 * @param isObject whether the mapper writes the type property by property. It has getters for a
 *     {@code Map} and a type with a serializer of its own too, but doesn't use them
 * @param reported the scalar type the serializer of each property reports, by the property's name
 */
record WrittenShapes(
    boolean isObject, Map<String, Supplier<SchemaKeyword>> reported, ObjectMapper mapper) {

  static WrittenShapes of(Class<?> type, ObjectMapper mapper) {
    Properties properties = new Properties(type);
    mapper.acceptJsonFormatVisitor(type, properties);
    return new WrittenShapes(properties.object, properties.reported, mapper);
  }

  /**
   * The schema of what is written for {@code property}, or null when its type describes it. An
   * empty one, any value, when that can't be known: a serializer needn't report what it writes, and
   * some of Jackson's own report another type than they write.
   */
  ObjectNode definition(BeanPropertyDefinition property) {
    AnnotatedMember accessor = property.getAccessor();
    JsonRawValue raw = accessor.getAnnotation(JsonRawValue.class);
    if (raw != null && raw.value()) {
      return definition();
    }
    JsonSerialize serialized = accessor.getAnnotation(JsonSerialize.class);
    if (serialized != null) {
      return serialized.using() == ToStringSerializer.class ? definition("string") : definition();
    }
    JsonFormat format = accessor.getAnnotation(JsonFormat.class);
    if (format != null
        && List.of(format.with()).contains(JsonFormat.Feature.WRITE_SINGLE_ELEM_ARRAYS_UNWRAPPED)) {
      return definition();
    }
    return switch (shapeOf(property)) {
      case ANY, NATURAL -> null;
      default -> shaped(property);
    };
  }

  private ObjectNode shaped(BeanPropertyDefinition property) {
    SchemaKeyword scalar = reported.getOrDefault(property.getName(), () -> null).get();
    if (scalar == null) {
      return definition();
    }
    ScalarShape own = new ScalarShape(null);
    mapper.acceptJsonFormatVisitor(property.getPrimaryType(), own);
    if (scalar == own.scalar()) {
      return null;
    }
    // A Duration reports an integer and writes its fraction.
    return definition(scalar == SchemaKeyword.TAG_TYPE_STRING ? "string" : "number");
  }

  static JsonFormat.Shape shapeOf(BeanPropertyDefinition property) {
    JsonFormat format = property.getAccessor().getAnnotation(JsonFormat.class);
    return format == null ? JsonFormat.Shape.ANY : format.shape();
  }

  private static ObjectNode definition() {
    return JsonNodeFactory.instance.objectNode();
  }

  private static ObjectNode definition(String type) {
    return definition().put("type", type);
  }

  /** Visits the properties of a type the mapper writes as an object. */
  private static final class Properties extends JsonFormatVisitorWrapper.Base {

    private final Class<?> type;
    private final Map<String, Supplier<SchemaKeyword>> reported = new HashMap<>();
    private boolean object;

    private Properties(Class<?> type) {
      this.type = type;
    }

    @Override
    public JsonObjectFormatVisitor expectObjectFormat(JavaType described) {
      // A reference such as AtomicReference reports the type it holds.
      object = described.hasRawClass(type);
      return new JsonObjectFormatVisitor.Base(getContext()) {
        @Override
        public void property(BeanProperty property) {
          report(property);
        }

        @Override
        public void optionalProperty(BeanProperty property) {
          report(property);
        }
      };
    }

    private void report(BeanProperty property) {
      reported.put(
          property.getName(),
          () -> {
            ScalarShape shape = new ScalarShape(getContext());
            getContext()
                .findPrimaryPropertySerializer(property.getType(), property)
                .acceptJsonFormatVisitor(shape, property.getType());
            return shape.scalar();
          });
    }
  }
}
