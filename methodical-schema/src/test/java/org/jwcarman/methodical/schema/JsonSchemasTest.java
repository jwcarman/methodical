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
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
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
