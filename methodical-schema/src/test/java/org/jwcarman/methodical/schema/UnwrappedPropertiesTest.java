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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.annotation.JsonValue;
import com.github.victools.jsonschema.generator.CustomDefinition;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Properties marked {@code @JsonUnwrapped}, whose own type's properties take their place. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UnwrappedPropertiesTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final JsonSchemas schemas = JsonSchemas.builder(mapper).requireProperties().build();
  private final JsonSchemas constrained =
      JsonSchemas.builder(mapper).annotations(new JakartaValidationAnnotations()).build();

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  public record Owner(@Size(max = 9) String name, int count) {}

  public record Plain(@JsonUnwrapped Owner owner, int z) {}

  public record Affixed(@JsonUnwrapped(prefix = "a_", suffix = "_z") Owner owner, int z) {}

  public static class Bean {
    @JsonUnwrapped(prefix = "a_", suffix = "_z")
    public Owner owner;

    public int z;
  }

  private static final String PLAIN =
      """
      {
        "type": "object",
        "properties": {
          "z": {"type": "integer"},
          "name": {"type": "string"},
          "count": {"type": "integer"}
        },
        "required": ["z", "count", "name"]
      }
      """;

  @Test
  void are_replaced_by_those_of_their_type() {
    assertSchema(schemas.forReading(Plain.class), PLAIN);
    assertSchema(schemas.forWriting(Plain.class), PLAIN);
  }

  @ParameterizedTest
  @ValueSource(classes = {Affixed.class, Bean.class})
  void have_their_prefix_and_suffix(Class<?> type) {
    String expected = PLAIN.replace("name", "a_name_z").replace("count", "a_count_z");

    assertSchema(schemas.forReading(type), expected);
    assertSchema(schemas.forWriting(type), expected);
  }

  public record Nested(@JsonUnwrapped(prefix = "n_") Affixed affixed) {}

  @Test
  void can_be_inside_one_another() {
    assertSchema(
        schemas.forReading(Nested.class),
        """
        {
          "type": "object",
          "properties": {
            "n_z": {"type": "integer"},
            "n_a_name_z": {"type": "string"},
            "n_a_count_z": {"type": "integer"}
          },
          "required": ["n_z", "n_a_count_z", "n_a_name_z"]
        }
        """);
  }

  public record Branch(@JsonUnwrapped Leaf leaf, List<Branch> branches) {}

  public record Leaf(String name, List<Leaf> leaves) {}

  @Test
  void can_be_in_a_type_that_has_itself_inside() {
    assertSchema(
        schemas.forReading(Branch.class),
        """
        {
          "$ref": "#/$defs/Branch",
          "$defs": {
            "Branch": {
              "type": "object",
              "properties": {
                "branches": {"type": "array", "items": {"$ref": "#/$defs/Branch"}},
                "leaves": {"type": "array", "items": {"$ref": "#/$defs/Leaf"}},
                "name": {"type": "string"}
              },
              "required": ["branches", "leaves", "name"]
            },
            "Leaf": {
              "type": "object",
              "properties": {
                "leaves": {"type": "array", "items": {"$ref": "#/$defs/Leaf"}},
                "name": {"type": "string"}
              },
              "required": ["leaves", "name"]
            }
          }
        }
        """);
  }

  public record Maybe(@JsonUnwrapped Optional<Owner> owner, int z) {}

  public record OrNull(@JsonUnwrapped @Nullable Owner owner, int z) {}

  public static class OrNullField {
    @JsonUnwrapped public @Nullable Owner owner;

    public int z;
  }

  @ParameterizedTest
  @ValueSource(classes = {Maybe.class, OrNull.class, OrNullField.class})
  void are_not_required_when_there_can_be_none(Class<?> type) {
    String expected = PLAIN.replace("\"z\", \"count\", \"name\"", "\"z\"");

    assertSchema(schemas.forReading(type), expected);
    assertSchema(schemas.forWriting(type), expected);
  }

  public record Unlisted(
      @JsonUnwrapped @JsonInclude(JsonInclude.Include.NON_NULL) Owner owner, int z) {}

  @Test
  void are_not_required_when_a_null_is_left_out() {
    assertSchema(
        schemas.forWriting(Unlisted.class), PLAIN.replace("\"z\", \"count\", \"name\"", "\"z\""));
  }

  public record Text(@JsonUnwrapped String text) {}

  public record Entries(@JsonUnwrapped Map<String, Integer> entries) {}

  public record Off(@JsonUnwrapped(enabled = false) Owner owner) {}

  @Test
  void are_written_as_they_are_when_they_are_no_object() {
    assertSchema(
        schemas.forWriting(Text.class).get("properties"), "{\"text\": {\"type\": \"string\"}}");
    assertThat(schemas.forWriting(Entries.class).get("properties").propertyNames())
        .containsExactly("entries");
    assertThat(schemas.forWriting(Off.class).get("properties").propertyNames())
        .containsExactly("owner");
  }

  /** The mapper finds no properties to read it from. */
  @Test
  void are_not_read_when_they_are_no_object() {
    assertSchema(schemas.forReading(Text.class), "{\"type\": \"object\", \"properties\": {}}");
  }

  public record Of<T>(@JsonUnwrapped T value, int z) {}

  @Test
  void are_those_of_a_type_argument() {
    assertSchema(schemas.forWriting(new TypeRef<Of<Owner>>() {}), PLAIN);
  }

  @Test
  void are_left_out_when_their_type_is_not_known() {
    assertSchema(
        schemas.forWriting(Of.class),
        """
        {"type": "object", "properties": {"z": {"type": "integer"}}, "required": ["z"]}
        """);
  }

  /** Read by a creator and written by a getter, with no field of the same name. */
  public static class Fieldless {
    private final Owner value;

    @JsonCreator
    public Fieldless(@JsonUnwrapped @NotNull Owner owner, @JsonProperty("z") int z) {
      this.value = new Owner(owner.name(), z);
    }

    @JsonUnwrapped
    public Owner getOwner() {
      return value;
    }
  }

  @Test
  void need_no_field() {
    assertThat(constrained.forReading(Fieldless.class).get("properties").propertyNames())
        .containsExactlyInAnyOrder("name", "count", "z");
    assertThat(constrained.forWriting(Fieldless.class).get("properties").propertyNames())
        .containsExactlyInAnyOrder("name", "count");
  }

  /** Its setter takes another type than its getter gives. */
  public static class Accessors {
    private Owner current = new Owner("", 0);

    @JsonUnwrapped
    @NotNull
    public Off getOwner() {
      return new Off(current);
    }

    public void setOwner(Owner owner) {
      this.current = owner;
    }
  }

  @Test
  void are_those_of_the_type_the_mapper_uses() {
    assertThat(constrained.forReading(Accessors.class).get("properties").propertyNames())
        .containsExactlyInAnyOrder("name", "count");
    assertThat(constrained.forWriting(Accessors.class).get("properties").propertyNames())
        .containsExactly("owner");
  }

  @Test
  void keep_the_constraints_inside_their_type() {
    assertThat(constrained.forReading(Affixed.class).at("/properties/a_name_z/maxLength").asInt())
        .isEqualTo(9);
  }

  public record Refused(@JsonUnwrapped @Size(max = 2) Owner owner) {}

  public record RefusedInside(@JsonUnwrapped Of<@Size(max = 2) String> of) {}

  @ParameterizedTest
  @ValueSource(classes = {Refused.class, RefusedInside.class})
  void are_refused_a_constraint_of_their_own(Class<?> type) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> constrained.forReading(type))
        .withMessageStartingWith("Cannot describe " + type.getName() + ": @Size");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> constrained.forWriting(type))
        .withMessageStartingWith("Cannot describe " + type.getName() + ": @Size");
  }

  public static class Valued {
    @JsonUnwrapped public Owner owner;

    @JsonValue
    public String text() {
      return "";
    }
  }

  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME)
  @JsonTypeName("typed")
  public record Typed(@JsonUnwrapped Owner owner) {}

  @Test
  void leave_how_the_type_itself_is_written() {
    assertSchema(schemas.forWriting(Valued.class), "{\"type\": \"string\"}");
    assertThat(schemas.forWriting(Typed.class).toString()).contains("\"@type\"", "\"name\"");
  }

  @Test
  void give_way_to_a_definition_of_your_own() {
    JsonSchemas own =
        JsonSchemas.builder(mapper)
            .configure(config ->
                config
                    .forTypesInGeneral()
                    .withCustomDefinitionProvider((type, context) ->
                        type.getErasedType() == Plain.class
                            ? new CustomDefinition(mapper.createObjectNode().put("type", "string"))
                            : null))
            .build();

    assertSchema(own.forWriting(Plain.class), "{\"type\": \"string\"}");
  }
}
