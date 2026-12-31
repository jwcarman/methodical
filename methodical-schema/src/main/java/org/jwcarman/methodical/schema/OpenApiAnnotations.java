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
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.reflect.AnnotatedElement;
import java.math.BigDecimal;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * OpenAPI annotations as schema keywords: from {@code @Schema} (or
 * {@code @ArraySchema(arraySchema)}) the title, description, example, bounds, {@code multipleOf},
 * lengths, format, pattern, allowable values and default; from {@code @ArraySchema} the item
 * counts; and from {@code @Parameter} the description, when {@code @Schema} gives none. A limit the
 * schema has already (from {@link JakartaValidationAnnotations}, say) holds too. victools' own
 * Swagger module does what only the generator can, such as leaving out what is hidden. Adapted from
 * clew.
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

  /** Registers victools' own Swagger module. */
  @Override
  public void configure(SchemaGeneratorConfigBuilder config) {
    config.with(new Swagger2Module());
  }

  @Override
  public void describe(AnnotatedElement element, ObjectNode schema) {
    Schema annotation = schemaOf(element);
    if (annotation != null) {
      applySchema(annotation, schema);
    }
    Parameter openApi = element.getAnnotation(Parameter.class);
    if (openApi != null && (annotation == null || annotation.description().isEmpty())) {
      putText(schema, DESCRIPTION, openApi.description());
    }
    ArraySchema array = element.getAnnotation(ArraySchema.class);
    if (array != null) {
      if (array.minItems() != Integer.MAX_VALUE) {
        SchemaNodes.atLeast(schema, "minItems", BigDecimal.valueOf(array.minItems()));
      }
      if (array.maxItems() != Integer.MIN_VALUE) {
        SchemaNodes.atMost(schema, "maxItems", BigDecimal.valueOf(array.maxItems()));
      }
      if (array.uniqueItems()) {
        schema.put("uniqueItems", true);
      }
    }
  }

  /** The parameter's {@code @Schema}, else its {@code @ArraySchema(arraySchema)}, as victools. */
  private static Schema schemaOf(AnnotatedElement element) {
    Schema annotation = element.getAnnotation(Schema.class);
    if (annotation != null) {
      return annotation;
    }
    ArraySchema array = element.getAnnotation(ArraySchema.class);
    return array == null ? null : array.arraySchema();
  }

  private static void applySchema(Schema annotation, ObjectNode schema) {
    String type = SchemaNodes.typeOf(schema);
    boolean scalar = "integer".equals(type) || "number".equals(type) || "boolean".equals(type);
    putText(schema, "title", annotation.title());
    putText(schema, DESCRIPTION, annotation.description());
    if (!annotation.example().isEmpty()) {
      schema.putArray("examples").add(typed(scalar, annotation.example()));
    }
    number(annotation.minimum())
        .ifPresent(bound ->
            SchemaNodes.atLeast(
                schema, annotation.exclusiveMinimum() ? "exclusiveMinimum" : "minimum", bound));
    number(annotation.maximum())
        .ifPresent(bound ->
            SchemaNodes.atMost(
                schema, annotation.exclusiveMaximum() ? "exclusiveMaximum" : "maximum", bound));
    if (annotation.multipleOf() != 0) {
      SchemaNodes.require(
          schema, "multipleOf", schema.numberNode(BigDecimal.valueOf(annotation.multipleOf())));
    }
    if (annotation.minLength() > 0) {
      SchemaNodes.atLeast(schema, "minLength", BigDecimal.valueOf(annotation.minLength()));
    }
    if (annotation.maxLength() != Integer.MAX_VALUE) {
      SchemaNodes.atMost(schema, "maxLength", BigDecimal.valueOf(annotation.maxLength()));
    }
    if (!"email".equals(schema.path("format").asString(""))) {
      // Jakarta's @Email enforces that one.
      putText(schema, "format", annotation.format());
    }
    // OpenAPI means a pattern as JSON Schema does (found anywhere), so it is not anchored.
    if (!annotation.pattern().isEmpty()) {
      SchemaNodes.require(schema, "pattern", schema.stringNode(annotation.pattern()));
    }
    if (annotation.allowableValues().length > 0) {
      ArrayNode values = schema.putArray("enum");
      for (String value : annotation.allowableValues()) {
        values.add(typed(scalar, value));
      }
    }
    if (!annotation.defaultValue().isEmpty()) {
      schema.set("default", typed(scalar, annotation.defaultValue()));
    }
  }

  /**
   * An annotation's text as a JSON value: for a number or boolean schema the value it spells, else
   * the text itself.
   */
  private static JsonNode typed(boolean scalar, String text) {
    if (scalar) {
      try {
        JsonNode value = JsonMapper.shared().readTree(text);
        if (value.isNumber() || value.isBoolean()) {
          return value;
        }
      } catch (JacksonException _) {
        // Not a number or boolean, so it stays text.
      }
    }
    return JsonNodeFactory.instance.stringNode(text);
  }

  private static void putText(ObjectNode schema, String keyword, String value) {
    if (!value.isEmpty()) {
      schema.put(keyword, value);
    }
  }

  /** The number {@code text} spells; none when it is unset (empty) or no number. */
  private static Optional<BigDecimal> number(String text) {
    try {
      return Optional.of(new BigDecimal(text));
    } catch (NumberFormatException _) {
      return Optional.empty();
    }
  }
}
