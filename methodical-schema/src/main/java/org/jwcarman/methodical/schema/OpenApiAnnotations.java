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

import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.module.swagger2.Swagger2Module;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.reflect.Parameter;
import java.math.BigDecimal;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * OpenAPI annotations as schema keywords. On the fields of the types described, victools' own
 * Swagger module writes them; on a method parameter, which victools never sees, this class writes
 * the same ones: from {@code @Schema} (or {@code @ArraySchema(arraySchema)}) the title,
 * description, example, bounds, {@code multipleOf}, lengths, format, pattern, allowable values and
 * default; from {@code @ArraySchema} the item counts; and from {@code @Parameter} the description,
 * when {@code @Schema} gives none. A bound, length, format or pattern already written (by {@link
 * JakartaValidationAnnotations}, say) is kept. Adapted from clew.
 *
 * <p>Needs {@code io.swagger.core.v3:swagger-annotations} and {@code
 * com.github.victools:jsonschema-module-swagger-2} on the class path.
 */
public final class OpenApiAnnotations implements AnnotationLibrary {

  private static final String DESCRIPTION = "description";

  /** Creates the library. */
  public OpenApiAnnotations() {
    // Nothing to set up.
  }

  /** victools' own Swagger module, for the fields of the types described. */
  @Override
  public void register(SchemaGeneratorConfigBuilder config) {
    config.with(new Swagger2Module());
  }

  @Override
  public void apply(Parameter parameter, ObjectNode schema, ObjectMapper mapper) {
    Schema annotation = schemaOf(parameter);
    if (annotation != null) {
      applySchema(annotation, schema, mapper);
    }
    io.swagger.v3.oas.annotations.Parameter openApi =
        parameter.getAnnotation(io.swagger.v3.oas.annotations.Parameter.class);
    if (openApi != null && !openApi.description().isEmpty() && !schema.has(DESCRIPTION)) {
      schema.put(DESCRIPTION, openApi.description());
    }
    ArraySchema array = parameter.getAnnotation(ArraySchema.class);
    if (array != null) {
      if (array.minItems() != Integer.MAX_VALUE) {
        putIfAbsent(schema, "minItems", array.minItems());
      }
      if (array.maxItems() != Integer.MIN_VALUE) {
        putIfAbsent(schema, "maxItems", array.maxItems());
      }
      if (array.uniqueItems()) {
        schema.put("uniqueItems", true);
      }
    }
  }

  /** The parameter's {@code @Schema}, else its {@code @ArraySchema(arraySchema)}, as victools. */
  private static Schema schemaOf(Parameter parameter) {
    Schema annotation = parameter.getAnnotation(Schema.class);
    if (annotation != null) {
      return annotation;
    }
    ArraySchema array = parameter.getAnnotation(ArraySchema.class);
    return array == null ? null : array.arraySchema();
  }

  private static void applySchema(Schema annotation, ObjectNode schema, ObjectMapper mapper) {
    String type = SchemaNodes.typeOf(schema);
    boolean scalar = "integer".equals(type) || "number".equals(type) || "boolean".equals(type);
    putText(schema, "title", annotation.title());
    putText(schema, DESCRIPTION, annotation.description());
    if (!annotation.example().isEmpty()) {
      schema.putArray("examples").add(typed(scalar, annotation.example(), mapper));
    }
    putNumber(
        schema,
        annotation.exclusiveMinimum() ? "exclusiveMinimum" : "minimum",
        annotation.minimum());
    putNumber(
        schema,
        annotation.exclusiveMaximum() ? "exclusiveMaximum" : "maximum",
        annotation.maximum());
    if (annotation.multipleOf() != 0) {
      schema.put("multipleOf", BigDecimal.valueOf(annotation.multipleOf()));
    }
    if (annotation.minLength() > 0) {
      putIfAbsent(schema, "minLength", annotation.minLength());
    }
    if (annotation.maxLength() != Integer.MAX_VALUE) {
      putIfAbsent(schema, "maxLength", annotation.maxLength());
    }
    putTextIfAbsent(schema, "format", annotation.format());
    // OpenAPI means a pattern as JSON Schema does (found anywhere), so it is not anchored.
    putTextIfAbsent(schema, "pattern", annotation.pattern());
    if (annotation.allowableValues().length > 0) {
      ArrayNode values = schema.putArray("enum");
      for (String value : annotation.allowableValues()) {
        values.add(typed(scalar, value, mapper));
      }
    }
    if (!annotation.defaultValue().isEmpty()) {
      schema.set("default", typed(scalar, annotation.defaultValue(), mapper));
    }
  }

  /**
   * An annotation's text as a JSON value: for a number or boolean schema the value it spells, else
   * the text itself.
   */
  private static JsonNode typed(boolean scalar, String text, ObjectMapper mapper) {
    if (scalar) {
      try {
        JsonNode value = mapper.readTree(text);
        if (value.isNumber() || value.isBoolean()) {
          return value;
        }
      } catch (JacksonException _) {
        // Not a number or boolean, so it stays text.
      }
    }
    return mapper.getNodeFactory().stringNode(text);
  }

  private static void putText(ObjectNode schema, String keyword, String value) {
    if (!value.isEmpty()) {
      schema.put(keyword, value);
    }
  }

  private static void putTextIfAbsent(ObjectNode schema, String keyword, String value) {
    if (!value.isEmpty() && !schema.has(keyword)) {
      schema.put(keyword, value);
    }
  }

  private static void putIfAbsent(ObjectNode schema, String keyword, int value) {
    if (!schema.has(keyword)) {
      schema.put(keyword, value);
    }
  }

  private static void putNumber(ObjectNode schema, String keyword, String value) {
    if (schema.has(keyword)) {
      return;
    }
    try {
      schema.put(keyword, new BigDecimal(value));
    } catch (NumberFormatException _) {
      // Unset (empty) or not a number, so it is no bound.
    }
  }
}
