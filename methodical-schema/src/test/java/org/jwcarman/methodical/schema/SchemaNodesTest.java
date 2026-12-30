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

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SchemaNodesTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();

  private ObjectNode node(String json) {
    return (ObjectNode) mapper.readTree(json);
  }

  private JsonNode orNull(String json) {
    return mapper.readTree(SchemaNodes.orNull(node(json)).toString());
  }

  @Test
  void a_single_type_gains_null() {
    assertThat(orNull("{\"type\":\"string\",\"description\":\"d\"}"))
        .isEqualTo(mapper.readTree("{\"type\":[\"string\",\"null\"],\"description\":\"d\"}"));
  }

  @Test
  void a_type_list_with_null_is_unchanged() {
    assertThat(orNull("{\"type\":[\"string\",\"null\"]}"))
        .isEqualTo(mapper.readTree("{\"type\":[\"string\",\"null\"]}"));
  }

  @Test
  void a_type_list_without_null_is_wrapped() {
    assertThat(orNull("{\"type\":[\"string\",\"integer\"]}"))
        .isEqualTo(
            mapper.readTree(
                "{\"anyOf\":[{\"type\":[\"string\",\"integer\"]},{\"type\":\"null\"}]}"));
  }

  @Test
  void a_typed_enum_is_wrapped() {
    assertThat(orNull("{\"type\":\"string\",\"enum\":[\"A\"]}"))
        .isEqualTo(
            mapper.readTree(
                "{\"anyOf\":[{\"type\":\"string\",\"enum\":[\"A\"]},{\"type\":\"null\"}]}"));
  }

  @Test
  void a_schema_saying_nothing_of_its_type_already_admits_null() {
    assertThat(orNull("{\"description\":\"anything\"}"))
        .isEqualTo(mapper.readTree("{\"description\":\"anything\"}"));
  }

  @Test
  void a_reference_is_wrapped_with_its_title_and_description_moved_up() {
    assertThat(orNull("{\"$ref\":\"#/$defs/Point\",\"title\":\"T\",\"description\":\"D\"}"))
        .isEqualTo(
            mapper.readTree(
                """
                {"title":"T","description":"D",
                 "anyOf":[{"$ref":"#/$defs/Point"},{"type":"null"}]}
                """));
  }

  @Test
  void the_type_of_a_schema() {
    assertThat(SchemaNodes.typeOf(node("{\"type\":\"string\"}"))).isEqualTo("string");
    assertThat(SchemaNodes.typeOf(node("{\"type\":[\"string\",\"null\"]}"))).isEqualTo("string");
    assertThat(SchemaNodes.typeOf(node("{\"type\":[\"string\",\"integer\"]}"))).isNull();
    assertThat(SchemaNodes.typeOf(node("{}"))).isNull();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"anyOf\": [{\"type\": \"string\"}, {\"type\": \"null\"}]} | {\"type\": \"string\"}",
        "{\"anyOf\": [{\"type\": \"null\"}, {\"$ref\": \"#\"}], \"title\": \"t\"} | {\"$ref\": \"#\"}",
        "{\"anyOf\": [{\"type\": \"string\"}, {\"type\": \"integer\"}]} |",
        "{\"anyOf\": [{\"type\": \"string\"}]} |",
        "{\"anyOf\": [true, {\"type\": \"null\"}]} |",
        "{\"anyOf\": [{\"type\": \"string\"}, {\"type\": \"object\"}, {\"type\": \"null\"}]} |",
        "{\"type\": \"string\"} |"
      })
  void the_value_besides_null_is_the_only_other_option(String schema, String value) {
    ObjectMapper mapper = JsonMapper.builder().build();
    ObjectNode node = (ObjectNode) mapper.readTree(schema);

    assertThat(SchemaNodes.besidesNull(node))
        .isEqualTo(value == null ? node : mapper.readTree(value));
  }
}
