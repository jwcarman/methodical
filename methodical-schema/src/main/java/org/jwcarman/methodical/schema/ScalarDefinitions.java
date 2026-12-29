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

import com.fasterxml.classmate.ResolvedType;
import com.github.victools.jsonschema.generator.CustomDefinition;
import com.github.victools.jsonschema.generator.CustomDefinitionProviderV2;
import com.github.victools.jsonschema.generator.SchemaGenerationContext;
import com.github.victools.jsonschema.generator.SchemaKeyword;
import java.net.URI;
import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.Period;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.jsonFormatVisitors.JsonBooleanFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonFormatVisitorWrapper;
import tools.jackson.databind.jsonFormatVisitors.JsonIntegerFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonNumberFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonStringFormatVisitor;
import tools.jackson.databind.node.ObjectNode;

/**
 * Describes a type as the binding mapper writes and reads it where the generator's own definition
 * would disagree, so that a JSON argument the mapper reads also fits the schema. Adapted from clew.
 *
 * <ul>
 *   <li>A type the mapper writes as a string, an integer, a number or a boolean ({@code Currency},
 *       {@code Locale}, {@code Year}, or the app's own type with {@code @JsonValue} or a scalar
 *       serializer) has that type, where the generator would describe its fields as an object.
 *   <li>A few types the generator describes with a {@code format} the mapper's own text fails: a
 *       {@code LocalTime} or {@code OffsetTime} the mapper may write without an offset or seconds,
 *       a {@code Duration} or {@code Period} that may be negative, and a {@code URI} that may be
 *       relative. {@code byte[]} (base64) and {@code char[]}, which the mapper writes as one
 *       string, and {@code JsonNode}, which is any value.
 * </ul>
 *
 * <p>Registered after any definitions of your own, so those win; ahead of the generator's built-in
 * ones, which is why a type the generator already describes as a scalar is left to it, keeping its
 * {@code format} ({@code date}, {@code date-time}, {@code uuid}).
 */
final class ScalarDefinitions implements CustomDefinitionProviderV2 {

  private static final String TYPE = "type";
  private static final String STRING = "string";

  /** The types with a definition of their own, as keywords and values in pairs. */
  private static final Map<Class<?>, List<String>> FIXED =
      Map.of(
          byte[].class, List.of(TYPE, STRING, "contentEncoding", "base64"),
          char[].class, List.of(TYPE, STRING),
          LocalTime.class, List.of(TYPE, STRING),
          OffsetTime.class, List.of(TYPE, STRING),
          Duration.class, List.of(TYPE, STRING),
          Period.class, List.of(TYPE, STRING),
          URI.class, List.of(TYPE, STRING, "format", "uri-reference"),
          JsonNode.class, List.of());

  private final ObjectMapper mapper;

  ScalarDefinitions(ObjectMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public CustomDefinition provideCustomSchemaDefinition(
      ResolvedType type, SchemaGenerationContext context) {
    Class<?> erased = type.getErasedType();
    List<String> fixed = FIXED.get(erased);
    if (fixed != null) {
      ObjectNode definition = context.getGeneratorConfig().createObjectNode();
      for (int i = 0; i < fixed.size(); i += 2) {
        definition.put(fixed.get(i), fixed.get(i + 1));
      }
      return inline(definition);
    }
    SchemaKeyword scalar = scalarOf(erased);
    if (scalar == null || !describedAsStructure(type, context)) {
      return null;
    }
    ObjectNode definition = context.getGeneratorConfig().createObjectNode();
    definition.put(context.getKeyword(SchemaKeyword.TAG_TYPE), context.getKeyword(scalar));
    return inline(definition);
  }

  /** The scalar type the mapper writes {@code type} as, or null when it writes something else. */
  private SchemaKeyword scalarOf(Class<?> type) {
    Shape shape = new Shape();
    mapper.acceptJsonFormatVisitor(type, shape);
    return shape.scalar;
  }

  /** Whether the generator's own definition of {@code type} is an object or an array. */
  private boolean describedAsStructure(ResolvedType type, SchemaGenerationContext context) {
    String standard =
        context
            .createStandardDefinition(type, this)
            .path(context.getKeyword(SchemaKeyword.TAG_TYPE))
            .asString();
    return standard.equals(context.getKeyword(SchemaKeyword.TAG_TYPE_OBJECT))
        || standard.equals(context.getKeyword(SchemaKeyword.TAG_TYPE_ARRAY));
  }

  /** Inline, with the attributes of the member it describes (a {@code @Pattern}, a description). */
  private static CustomDefinition inline(ObjectNode definition) {
    return new CustomDefinition(
        definition, CustomDefinition.INLINE_DEFINITION, CustomDefinition.INCLUDING_ATTRIBUTES);
  }

  /** Records the scalar type the mapper's serializer reports, if it reports one. */
  private static final class Shape extends JsonFormatVisitorWrapper.Base {

    private SchemaKeyword scalar;

    @Override
    public JsonStringFormatVisitor expectStringFormat(JavaType type) {
      scalar = SchemaKeyword.TAG_TYPE_STRING;
      return null;
    }

    @Override
    public JsonIntegerFormatVisitor expectIntegerFormat(JavaType type) {
      scalar = SchemaKeyword.TAG_TYPE_INTEGER;
      return null;
    }

    @Override
    public JsonNumberFormatVisitor expectNumberFormat(JavaType type) {
      scalar = SchemaKeyword.TAG_TYPE_NUMBER;
      return null;
    }

    @Override
    public JsonBooleanFormatVisitor expectBooleanFormat(JavaType type) {
      scalar = SchemaKeyword.TAG_TYPE_BOOLEAN;
      return null;
    }
  }
}
