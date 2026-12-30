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

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonValue;
import com.github.victools.jsonschema.generator.CustomDefinition;
import io.swagger.v3.oas.annotations.media.Schema;
import java.io.File;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.OffsetTime;
import java.time.Period;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BindingDefinitionsTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final MethodSchemas schemas =
      MethodSchemas.builder(mapper).annotations(new OpenApiAnnotations()).build();

  private JsonNode schemaOf(Class<?> type) {
    return schemas.schemaOf(TypeRef.of(type));
  }

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  /** A type of the app's own that the mapper writes as text. */
  public record Sku(String code) {
    @JsonValue
    public String text() {
      return code;
    }
  }

  /** A type of the app's own that the mapper writes as a decimal number. */
  public record Price(BigDecimal amount) {
    @JsonValue
    public BigDecimal value() {
      return amount;
    }
  }

  /** A collection of the app's own that the mapper writes as one string. */
  public static class Tags extends ArrayList<String> {
    private static final long serialVersionUID = 1L;

    @JsonValue
    public String joined() {
      return String.join(",", this);
    }
  }

  public record Payment(@Schema(description = "ISO 4217 code") Currency currency, Sku sku) {}

  public enum Color {
    RED,
    GREEN
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        Currency.class,
        Locale.class,
        Charset.class,
        YearMonth.class,
        MonthDay.class,
        ZoneOffset.class,
        InetAddress.class,
        java.util.regex.Pattern.class,
        File.class,
        Path.class,
        TimeZone.class,
        URL.class,
        StringBuilder.class,
        Sku.class
      })
  void a_type_the_mapper_writes_as_text_is_a_string(Class<?> type) {
    assertSchema(schemaOf(type), "{\"type\":\"string\"}");
  }

  @ParameterizedTest
  @ValueSource(classes = {Year.class, AtomicInteger.class, AtomicLong.class})
  void a_type_the_mapper_writes_as_a_whole_number_is_an_integer(Class<?> type) {
    assertSchema(schemaOf(type), "{\"type\":\"integer\"}");
  }

  @Test
  void a_collection_the_mapper_writes_as_text_is_a_string() {
    assertSchema(schemaOf(Tags.class), "{\"type\":\"string\"}");
  }

  @Test
  void a_type_the_mapper_writes_as_a_decimal_is_a_number() {
    assertSchema(schemaOf(Price.class), "{\"type\":\"number\"}");
  }

  @Test
  void a_type_the_mapper_writes_as_a_boolean_is_a_boolean() {
    assertSchema(schemaOf(AtomicBoolean.class), "{\"type\":\"boolean\"}");
  }

  @ParameterizedTest
  @ValueSource(classes = {byte.class, Byte.class})
  void a_byte_is_an_integer_in_its_range(Class<?> type) {
    assertSchema(schemaOf(type), "{\"type\":\"integer\",\"minimum\":-128,\"maximum\":127}");
  }

  @Test
  void a_byte_array_is_base64_text() {
    assertSchema(schemaOf(byte[].class), "{\"type\":\"string\",\"contentEncoding\":\"base64\"}");
  }

  @Test
  void a_char_array_is_text() {
    assertSchema(schemaOf(char[].class), "{\"type\":\"string\"}");
  }

  @ParameterizedTest
  @ValueSource(classes = {LocalTime.class, OffsetTime.class, Duration.class, Period.class})
  void a_time_the_mapper_writes_outside_its_format_has_no_format(Class<?> type) {
    assertSchema(schemaOf(type), "{\"type\":\"string\"}");
  }

  @Test
  void a_uri_may_be_relative() {
    assertSchema(schemaOf(URI.class), "{\"type\":\"string\",\"format\":\"uri-reference\"}");
  }

  @Test
  void a_json_node_is_any_value() {
    assertSchema(schemaOf(JsonNode.class), "{}");
  }

  @Test
  void a_type_the_generator_already_describes_as_text_keeps_its_format() {
    assertSchema(schemaOf(LocalDate.class), "{\"type\":\"string\",\"format\":\"date\"}");
    assertSchema(schemaOf(UUID.class), "{\"type\":\"string\",\"format\":\"uuid\"}");
  }

  @Test
  void an_enum_keeps_its_values() {
    assertSchema(schemaOf(Color.class), "{\"type\":\"string\",\"enum\":[\"RED\",\"GREEN\"]}");
  }

  @Test
  void a_type_the_mapper_writes_as_an_object_is_left_to_the_generator() {
    assertSchema(
        schemaOf(MethodSchemasTest.Point.class),
        """
        {"type":"object","properties":{"x":{"type":"integer"},"y":{"type":"integer"}}}
        """);
  }

  @Test
  void a_member_of_such_a_type_is_a_string_and_keeps_its_annotations() {
    assertSchema(
        schemaOf(Payment.class),
        """
        {"type":"object","properties":{
          "currency":{"type":"string","description":"ISO 4217 code"},
          "sku":{"type":"string"}}}
        """);
  }

  @Test
  void a_definition_of_your_own_wins() {
    MethodSchemas custom =
        MethodSchemas.builder(mapper)
            .configure(config ->
                config
                    .forTypesInGeneral()
                    .withCustomDefinitionProvider((type, context) ->
                        type.getErasedType() == Currency.class
                            ? new CustomDefinition(
                                context
                                    .getGeneratorConfig()
                                    .createObjectNode()
                                    .put("type", "string")
                                    .put("minLength", 3))
                            : null))
            .build();

    assertSchema(
        custom.schemaOf(TypeRef.of(Currency.class)), "{\"type\":\"string\",\"minLength\":3}");
  }

  public enum Nothing {}

  public enum Single {
    ONLY
  }

  public enum Level {
    LOW(1),
    HIGH(2);

    private final int code;

    Level(int code) {
      this.code = code;
    }

    @JsonValue
    public int code() {
      return code;
    }
  }

  public enum Mixed {
    NUMBER,
    TEXT;

    @JsonValue
    public Object value() {
      return this == NUMBER ? 1 : "text";
    }
  }

  @Test
  void a_single_constant_enum_is_a_const() {
    assertSchema(schemaOf(Single.class), "{\"type\":\"string\",\"const\":\"ONLY\"}");
  }

  @Test
  void an_enum_written_as_numbers_is_an_integer() {
    assertSchema(schemaOf(Level.class), "{\"type\":\"integer\",\"enum\":[1,2]}");
  }

  @Test
  void an_enum_written_as_mixed_values_lists_them_without_a_type() {
    assertSchema(schemaOf(Mixed.class), "{\"enum\":[1,\"text\"]}");
  }

  @Test
  void an_enum_without_constants_is_left_to_the_generator() {
    assertThat(schemaOf(Nothing.class).has("enum")).isFalse();
  }

  @Test
  void an_optional_item_is_its_value_or_null() {
    assertSchema(
        schemas.schemaOf(new TypeRef<List<Optional<String>>>() {}),
        "{\"type\":\"array\",\"items\":{\"type\":[\"string\",\"null\"]}}");
  }

  @Test
  void an_optional_int_item_is_an_integer_or_null() {
    assertSchema(
        schemas.schemaOf(new TypeRef<List<OptionalInt>>() {}),
        "{\"type\":\"array\",\"items\":{\"type\":[\"integer\",\"null\"]}}");
  }

  @Test
  void a_raw_optional_is_any_value() {
    assertThat(schemas.schemaOf(TypeRef.of(Optional.class)).has("type")).isFalse();
  }

  @Test
  void your_settings_are_not_run_on_the_fields_of_a_type_described_as_text() {
    List<String> seen = new ArrayList<>();
    MethodSchemas own =
        MethodSchemas.builder(JsonMapper.builder().build())
            .configure(config ->
                config
                    .forFields()
                    .withInstanceAttributeOverride((_, field, _) -> seen.add(field.getName())))
            .build();

    assertThat(own.schemaOf(TypeRef.of(YearMonth.class)).path("type").asString())
        .isEqualTo("string");
    assertThat(seen).isEmpty();
  }
}
