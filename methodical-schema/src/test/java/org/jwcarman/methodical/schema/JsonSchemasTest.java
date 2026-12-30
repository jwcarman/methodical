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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Schemas of a type, without a method. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class JsonSchemasTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final JsonSchemas schemas =
      JsonSchemas.builder(mapper)
          .annotations(new JakartaValidationAnnotations())
          .requireProperties()
          .build();

  public record Account(
      @Size(max = 8) String name,
      @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String password) {}

  public record Dated(@Past LocalDate date) {}

  public static class Service {
    public Account update(Account account) {
      return account;
    }
  }

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  @Test
  void for_reading_describe_what_the_mapper_accepts() {
    assertSchema(
        schemas.forReading(Account.class),
        """
        {
          "type": "object",
          "properties": {
            "name": {"type": "string", "maxLength": 8},
            "password": {"type": "string", "writeOnly": true}
          },
          "required": ["name", "password"]
        }
        """);
  }

  @Test
  void for_writing_describe_what_the_mapper_produces() {
    assertSchema(
        schemas.forWriting(Account.class),
        """
        {
          "type": "object",
          "properties": {"name": {"type": "string", "maxLength": 8}},
          "required": ["name"]
        }
        """);
  }

  @Test
  void a_generic_type_is_described_in_either_direction() {
    TypeRef<List<Account>> accounts = new TypeRef<>() {};

    assertThat(schemas.forReading(accounts).at("/items"))
        .isEqualTo(schemas.forReading(Account.class));
    assertThat(schemas.forWriting(accounts).at("/items"))
        .isEqualTo(schemas.forWriting(Account.class));
  }

  @Test
  void a_method_is_described_by_the_same_rules() throws NoSuchMethodException {
    Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                Service.class.getMethod("update", Account.class), new Service(), JsonNode.class)
            .resolver(json)
            .build();
    MethodSchemas methods = MethodSchemas.create(schemas);

    assertThat(methods.parameters(invoker, json).at("/properties/account"))
        .isEqualTo(schemas.forReading(Account.class));
    assertThat(methods.returns(invoker)).contains(schemas.forWriting(Account.class));
    assertThat(methods.mapper()).isSameAs(schemas.mapper()).isSameAs(mapper);
  }

  @Test
  void a_mapper_alone_describes_methods_with_the_defaults() throws NoSuchMethodException {
    Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                Service.class.getMethod("update", Account.class), new Service(), JsonNode.class)
            .resolver(json)
            .build();

    assertThat(MethodSchemas.create(mapper).returns(invoker))
        .contains(JsonSchemas.create(mapper).forWriting(Account.class));
  }

  @Test
  void a_constraint_no_schema_enforces_is_refused_in_either_direction() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(Dated.class))
        .withMessageContaining("@Past");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forWriting(Dated.class))
        .withMessageContaining("@Past");
  }

  static class Codes<T> extends TypeRef<List<@Size(max = 2) T>> {}

  @Test
  void constraints_inside_a_type_written_out_are_described() {
    assertSchema(
        schemas.forReading(new TypeRef<List<@Size(max = 2) String>>() {}),
        "{\"type\": \"array\", \"items\": {\"type\": \"string\", \"maxLength\": 2}}");
    assertSchema(
        schemas.forWriting(new TypeRef<@Size(max = 2) String>() {}),
        "{\"type\": \"string\", \"maxLength\": 2}");
    assertSchema(
        schemas.forReading(new TypeRef<Map<@Size(max = 2) String, @Min(1) Integer>>() {}),
        """
        {
          "type": "object",
          "propertyNames": {"maxLength": 2},
          "additionalProperties": {"type": "integer", "minimum": 1}
        }
        """);
    assertSchema(
        schemas.forReading(new Codes<String>() {}),
        "{\"type\": \"array\", \"items\": {\"type\": \"string\", \"maxLength\": 2}}");
  }

  @Test
  void one_inside_a_type_written_out_that_no_schema_enforces_is_refused() {
    TypeRef<?> dates = new TypeRef<List<@Past LocalDate>>() {};
    TypeRef<?> between = new Codes<@Size(min = 1) String>() {};

    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(dates))
        .withMessageStartingWith("Cannot describe java.util.List<java.time.LocalDate>")
        .withMessageContaining("@Past");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forWriting(between))
        .withMessageContaining("@Size");
  }

  @Test
  void a_return_type_mapper_can_write_out_a_type_with_constraints() throws NoSuchMethodException {
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                Service.class.getMethod("update", Account.class), new Service(), JsonNode.class)
            .resolver(new Jackson3ParameterResolver(mapper))
            .build();
    MethodSchemas methods =
        MethodSchemas.builder(schemas)
            .returnType(_ -> new TypeRef<List<@Size(max = 2) String>>() {})
            .build();

    assertThat(methods.returns(invoker).orElseThrow().at("/items/maxLength").asInt()).isEqualTo(2);
  }

  @ParameterizedTest
  @ValueSource(classes = {void.class, Void.class})
  void nothing_is_not_a_type_to_describe(Class<?> type) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(type))
        .withMessage("Cannot describe " + type.getTypeName() + ": it has no value");
    assertThatIllegalArgumentException().isThrownBy(() -> schemas.forWriting(type));
  }

  public record Titled(@NotNull String title, String subtitle) {}

  @Test
  void a_constraint_that_refuses_null_requires_a_property_that_is_written() {
    JsonSchemas constrained =
        JsonSchemas.builder(mapper).annotations(new JakartaValidationAnnotations()).build();

    assertThat(constrained.forWriting(Titled.class).get("required")).hasToString("[\"title\"]");
  }

  @Test
  void a_type_is_needed() {
    Class<?> noClass = null;
    TypeRef<?> noType = null;

    assertThatNullPointerException()
        .isThrownBy(() -> schemas.forReading(noClass))
        .withMessage("type");
    assertThatNullPointerException()
        .isThrownBy(() -> schemas.forReading(noType))
        .withMessage("type");
    assertThatNullPointerException()
        .isThrownBy(() -> schemas.forWriting(noClass))
        .withMessage("type");
    assertThatNullPointerException()
        .isThrownBy(() -> schemas.forWriting(noType))
        .withMessage("type");
  }
}
