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
import com.github.victools.jsonschema.generator.OptionPreset;
import com.github.victools.jsonschema.generator.SchemaGenerationContext;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.generator.SchemaKeyword;
import com.github.victools.jsonschema.generator.SchemaVersion;
import com.github.victools.jsonschema.module.jackson.JacksonSchemaModule;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.Period;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.jsonFormatVisitors.JsonBooleanFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonFormatVisitorWrapper;
import tools.jackson.databind.jsonFormatVisitors.JsonIntegerFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonNumberFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonStringFormatVisitor;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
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
 *       relative. A {@code byte}, {@code long} or {@code float}, bounded to the range it holds,
 *       since the mapper changes some numbers outside it; {@code byte[]} (base64) and {@code
 *       char[]}, which the mapper writes as one string, and {@code JsonNode}, which is any value.
 *   <li>An enum is described by the values the mapper writes for its constants, so a {@code
 *       toString()} override, {@code @JsonValue}, {@code @JsonProperty}, {@code @EnumNaming} and
 *       the mapper's enum features all count.
 *   <li>An {@code Optional} of any kind inside a container (a list item, a map value) is its value
 *       or {@code null}, as the mapper reads an empty one. A member or parameter of that type is
 *       unwrapped before it gets here.
 * </ul>
 *
 * <p>Registered after any definitions of your own, so those win; ahead of the generator's built-in
 * ones, which is why a type the generator already describes as a scalar is left to it, keeping its
 * {@code format} ({@code date}, {@code date-time}, {@code uuid}).
 */
final class BindingDefinitions implements CustomDefinitionProviderV2 {

  private static final String TYPE = "type";
  private static final String MINIMUM = "minimum";

  /**
   * A {@code byte} the mapper reads from -128 to 255, taking 128 to 255 as negative: only the range
   * it holds is let through. The generator alone describes it as a string.
   */
  private static final ObjectNode BYTE =
      definition().put(TYPE, "integer").put(MINIMUM, Byte.MIN_VALUE).put("maximum", Byte.MAX_VALUE);

  /**
   * A {@code long}: the mapper reads 2^63 written as a decimal as {@link Long#MAX_VALUE}. The bound
   * is that number, excluded, since validators that compare as {@code long} round it the same way.
   * It has no minimum: the mapper refuses a smaller number itself, and with one networknt's error
   * for a number out of range names no argument.
   */
  private static final ObjectNode LONG =
      definition().put(TYPE, "integer").put("exclusiveMaximum", BigInteger.TWO.pow(63));

  /**
   * A {@code float}: the mapper reads a larger number as an infinity. It does so for a {@code
   * double} too, but only past what a JSON number is commonly held in, which validators refuse
   * themselves, so a {@code double} is spared the bounds.
   */
  private static final ObjectNode FLOAT =
      definition()
          .put(TYPE, "number")
          .put(MINIMUM, new BigDecimal(Float.toString(-Float.MAX_VALUE)))
          .put("maximum", new BigDecimal(Float.toString(Float.MAX_VALUE)));

  /** The types with a definition of their own. */
  private static final Map<Class<?>, ObjectNode> FIXED =
      Map.ofEntries(
          Map.entry(byte.class, BYTE),
          Map.entry(Byte.class, BYTE),
          Map.entry(long.class, LONG),
          Map.entry(Long.class, LONG),
          Map.entry(float.class, FLOAT),
          Map.entry(Float.class, FLOAT),
          Map.entry(byte[].class, string().put("contentEncoding", "base64")),
          Map.entry(char[].class, string()),
          Map.entry(LocalTime.class, string()),
          Map.entry(OffsetTime.class, string()),
          Map.entry(Duration.class, string()),
          Map.entry(Period.class, string()),
          Map.entry(URI.class, string().put("format", "uri-reference")),
          Map.entry(JsonNode.class, definition()));

  /** The value inside each {@code Optional} that has no type argument. */
  private static final Map<Class<?>, Class<?>> OPTIONAL_PRIMITIVES =
      Map.of(
          OptionalInt.class, Integer.class,
          OptionalLong.class, Long.class,
          OptionalDouble.class, Double.class);

  private final ObjectMapper mapper;
  private final UndescribedAnnotations undescribed;
  private final SchemaGenerator generator;

  BindingDefinitions(ObjectMapper mapper, UndescribedAnnotations undescribed) {
    this.mapper = mapper;
    this.undescribed = undescribed;
    this.generator =
        new SchemaGenerator(
            new SchemaGeneratorConfigBuilder(
                    mapper, SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON)
                .with(new JacksonSchemaModule())
                .build());
  }

  @Override
  public CustomDefinition provideCustomSchemaDefinition(
      ResolvedType type, SchemaGenerationContext context) {
    Class<?> erased = type.getErasedType();
    ObjectNode fixed = FIXED.get(erased);
    if (fixed != null) {
      return inline(fixed.deepCopy());
    }
    ResolvedType value = optionalValue(type, context);
    if (value != null) {
      ObjectNode reference = context.createDefinitionReference(value);
      // The generator fills in an empty reference later: as it is, it would admit anything.
      return inline(
          reference.isEmpty() ? SchemaNodes.anyOfNull(reference) : context.makeNullable(reference));
    }
    if (erased.isEnum()) {
      return enumDefinition(erased, context);
    }
    SchemaKeyword scalar = scalarOf(erased);
    if (scalar == null || !describedAsStructure(type)) {
      return null;
    }
    ObjectNode definition = context.getGeneratorConfig().createObjectNode();
    definition.put(context.getKeyword(SchemaKeyword.TAG_TYPE), context.getKeyword(scalar));
    undescribed.ofValue(erased, definition);
    return inline(definition);
  }

  /** The value an {@code Optional} of any kind holds, or null when {@code type} is not one. */
  private static ResolvedType optionalValue(ResolvedType type, SchemaGenerationContext context) {
    Class<?> erased = type.getErasedType();
    if (erased == Optional.class) {
      // A raw Optional's argument resolves as Object.
      return type.typeParametersFor(Optional.class).getFirst();
    }
    Class<?> primitive = OPTIONAL_PRIMITIVES.get(erased);
    return primitive == null ? null : context.getTypeContext().resolve(primitive);
  }

  /**
   * An enum's values as the mapper writes them, with their {@code type} when they share one: one
   * constant as {@code const}, more as {@code enum}. An enum without constants is left to the
   * generator.
   */
  private CustomDefinition enumDefinition(Class<?> type, SchemaGenerationContext context) {
    Object[] constants = type.getEnumConstants();
    if (constants.length == 0) {
      return null;
    }
    ArrayNode values = JsonNodeFactory.instance.arrayNode();
    for (Object constant : constants) {
      values.add(mapper.valueToTree(constant));
    }
    ObjectNode definition = context.getGeneratorConfig().createObjectNode();
    if (values.valueStream().allMatch(JsonNode::isString)) {
      definition.put(TYPE, context.getKeyword(SchemaKeyword.TAG_TYPE_STRING));
    } else if (values.valueStream().allMatch(JsonNode::isIntegralNumber)) {
      definition.put(TYPE, context.getKeyword(SchemaKeyword.TAG_TYPE_INTEGER));
    }
    if (values.size() == 1) {
      definition.set(context.getKeyword(SchemaKeyword.TAG_CONST), values.get(0));
    } else {
      definition.set(context.getKeyword(SchemaKeyword.TAG_ENUM), values);
    }
    return new CustomDefinition(definition);
  }

  /** The scalar type the mapper writes {@code type} as, or null when it writes something else. */
  private SchemaKeyword scalarOf(Class<?> type) {
    Shape shape = new Shape();
    mapper.acceptJsonFormatVisitor(type, shape);
    return shape.scalar;
  }

  /**
   * Whether the generator's own definition of {@code type} is an object or an array. Asked of a
   * generator without your settings, which would otherwise be run on the private fields of a type
   * that is described as a scalar in the end.
   */
  private boolean describedAsStructure(ResolvedType type) {
    String own = generator.generateSchema(type).path(TYPE).asString("");
    return own.equals("object") || own.equals("array");
  }

  private static ObjectNode definition() {
    return JsonNodeFactory.instance.objectNode();
  }

  private static ObjectNode string() {
    return definition().put(TYPE, "string");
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
