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
package org.jwcarman.methodical.schema.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.methodical.schema.MethodSchemas;
import org.jwcarman.specular.TypeRef;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** What a schema refuses, so that no value is changed or let through unnoticed. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RefusedValuesTest {

  /** Decimals read as doubles, and as they are written. */
  static Stream<ObjectMapper> mappers() {
    return Stream.of(
        JsonMapper.builder().build(),
        JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build());
  }

  private static boolean accepts(ObjectMapper mapper, Class<?> type, String json) {
    JsonNode schema = MethodSchemas.create(mapper).schemaOf(TypeRef.of(type));
    return SchemaValidator.compile(schema).validate(mapper.readTree(json)).isEmpty();
  }

  @ParameterizedTest
  @MethodSource("mappers")
  void a_long_past_its_range_which_the_mapper_would_change(ObjectMapper mapper) {
    assertThat(accepts(mapper, long.class, "9223372036854775807")).isTrue();
    assertThat(accepts(mapper, long.class, "-9223372036854775808")).isTrue();
    assertThat(accepts(mapper, long.class, "9223372036854775808")).isFalse();
    assertThat(accepts(mapper, long.class, "9223372036854775808.0")).isFalse();
  }

  /** So the schema has no minimum, and the caller is told by the binding failure instead. */
  @ParameterizedTest
  @ValueSource(strings = {"-9223372036854775809", "-9223372036854777856.0", "-1e19"})
  void the_mapper_itself_refuses_a_long_below_its_range(String json) {
    ObjectMapper mapper = JsonMapper.builder().build();

    assertThat(accepts(mapper, long.class, json)).isTrue();
    assertThatExceptionOfType(JacksonException.class)
        .isThrownBy(() -> mapper.readValue(json, long.class));
  }

  public record Call(long id) {}

  @ParameterizedTest
  @ValueSource(strings = {"1e19", "1e300", "1e400"})
  void a_long_far_past_its_range_names_the_argument(String json) {
    ObjectMapper mapper = JsonMapper.builder().build();
    SchemaValidator validator =
        SchemaValidator.compile(MethodSchemas.create(mapper).schemaOf(TypeRef.of(Call.class)));

    assertThat(validator.validate(mapper.readTree("{\"id\": " + json + "}")))
        .extracting(SchemaViolation::pointer)
        .containsExactly("/id");
  }

  @ParameterizedTest
  @MethodSource("mappers")
  void a_float_the_mapper_would_read_as_infinite(ObjectMapper mapper) {
    assertThat(accepts(mapper, float.class, "3.4028235E38")).isTrue();
    assertThat(accepts(mapper, float.class, "-3.4028235E38")).isTrue();
    assertThat(accepts(mapper, float.class, "1e39")).isFalse();
    assertThat(accepts(mapper, float.class, "-1e39")).isFalse();
  }

  @ParameterizedTest
  @MethodSource("mappers")
  void a_double_the_mapper_would_read_as_infinite(ObjectMapper mapper) {
    assertThat(accepts(mapper, double.class, "1.7e308")).isTrue();
    assertThat(accepts(mapper, double.class, "1e309")).isFalse();
  }

  /** The JDK's own {@code $} would find a match before a final line terminator. */
  @ParameterizedTest
  @ValueSource(strings = {"^[a-z]+$", "^(?:[a-z]+|x)$", "^(?i:[a-z]+)$"})
  void a_line_terminator_after_a_whole_value_pattern(String pattern) {
    ObjectMapper mapper = JsonMapper.builder().build();
    SchemaValidator validator =
        SchemaValidator.compile(
            mapper.createObjectNode().put("type", "string").put("pattern", pattern));

    assertThat(validator.validate(mapper.getNodeFactory().stringNode("abc"))).isEmpty();
    assertThat(Stream.of("abc\n", "abc\r", "abc\r\n", "abc\u2028", "1abc", "abc!"))
        .noneMatch(text -> validator.validate(mapper.getNodeFactory().stringNode(text)).isEmpty());
  }

  @Test
  void a_character_after_an_escaped_dollar() {
    ObjectMapper mapper = JsonMapper.builder().build();
    SchemaValidator validator =
        SchemaValidator.compile(mapper.createObjectNode().put("pattern", "^^a\\$$"));

    assertThat(validator.validate(mapper.getNodeFactory().stringNode("a$"))).isEmpty();
    assertThat(validator.validate(mapper.getNodeFactory().stringNode("a$zzz"))).isNotEmpty();
  }
}
