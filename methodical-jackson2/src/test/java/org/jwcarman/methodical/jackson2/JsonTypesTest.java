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
package org.jwcarman.methodical.jackson2;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class JsonTypesTest {

  private final ObjectMapper mapper = new ObjectMapper();

  record Point(int x, int y) {}

  /** Two fields claim one property, so Jackson cannot describe the type. */
  public static class Conflicting {
    @JsonProperty("a")
    public int first;

    @JsonProperty("a")
    public int second;
  }

  private String of(java.lang.reflect.Type type) {
    return JsonTypes.of(mapper, mapper.constructType(type));
  }

  @Test
  void types_are_described_as_the_mapper_writes_them() throws Exception {
    assertThat(of(int.class)).isEqualTo("integer");
    assertThat(of(long.class)).isEqualTo("integer");
    assertThat(of(double.class)).isEqualTo("number");
    assertThat(of(String.class)).isEqualTo("string");
    assertThat(of(boolean.class)).isEqualTo("boolean");
    assertThat(of(Point.class)).isEqualTo("object");
    assertThat(of(Map.class)).isEqualTo("object");
    assertThat(of(List.class)).isEqualTo("array");
    assertThat(of(int[].class)).isEqualTo("array");
  }

  @Test
  void an_optional_without_the_jdk8_module_has_no_json_type() throws Exception {
    assertThat(of(Holder.class.getMethod("hold", Optional.class).getGenericParameterTypes()[0]))
        .isNull();
  }

  @Test
  void a_type_the_mapper_cannot_describe_has_no_json_type() throws Exception {
    assertThat(of(JsonNode.class)).isNull();
    assertThat(of(Conflicting.class)).isNull();
  }

  @Test
  void object_is_described_as_an_object() throws Exception {
    assertThat(of(Object.class)).isEqualTo("object");
  }

  public static class Holder {
    public void hold(Optional<Integer> value) {
      // no-op
    }
  }

  @ParameterizedTest
  @CsvSource({
    "'\"text\"', string",
    "true, boolean",
    "'[1]', array",
    "'{}', object",
    "1, integer",
    "1.5, number",
  })
  void values_are_described_by_their_json_type(String json, String type) throws Exception {
    assertThat(JsonTypes.of(mapper.readTree(json))).isEqualTo(type);
  }

  @Test
  void json_null_has_no_json_type() throws Exception {
    assertThat(JsonTypes.of(mapper.readTree("null"))).isNull();
  }

  @ParameterizedTest
  @CsvSource({
    "integer, '\"x\"', integer",
    "string, '[1]', string",
    "number, true, number",
    "integer, 1.5, integer",
    "string, 1, string",
  })
  void the_expectation_is_kept_when_the_value_has_another_type(
      String expected, String json, String kept) throws Exception {
    assertThat(JsonTypes.expected(expected, mapper.readTree(json))).isEqualTo(kept);
  }

  @ParameterizedTest
  @CsvSource({"integer, 99999999999", "string, '\"soon\"'", "number, 1", "number, 1.5"})
  void the_expectation_is_dropped_when_the_value_already_has_that_type(String expected, String json)
      throws Exception {
    assertThat(JsonTypes.expected(expected, mapper.readTree(json))).isNull();
  }

  @Test
  void no_expectation_stays_none() throws Exception {
    assertThat(JsonTypes.expected(null, mapper.readTree("1"))).isNull();
  }
}
