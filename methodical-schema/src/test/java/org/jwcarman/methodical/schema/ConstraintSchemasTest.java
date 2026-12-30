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

import com.github.victools.jsonschema.generator.CustomDefinition;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.Serial;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Constraints as Jakarta Validation means them, wherever they are written. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ConstraintSchemasTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
  private final MethodSchemas schemas =
      MethodSchemas.builder(mapper)
          .annotations(new JakartaValidationAnnotations())
          .annotations(new OpenApiAnnotations())
          .build();

  private ObjectNode parameters(Object target, String name) {
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                MethodSchemasTest.method(target.getClass(), name), target, JsonNode.class)
            .resolver(json)
            .build();
    return schemas.parameters(invoker, json);
  }

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  @Nested
  class Patterns {

    public record Fields(
        @Pattern(regexp = "[a-z]+") String word,
        @Pattern(regexp = "a|b") String either,
        @Pattern(regexp = "^\\d{3}$") String anchored,
        @Pattern(regexp = "^a\\$") String dollar,
        @Pattern(regexp = "^a") String startOnly,
        @Pattern(regexp = "a$") String endOnly,
        @Pattern(
                regexp = "a.b",
                flags = {Pattern.Flag.CASE_INSENSITIVE, Pattern.Flag.DOTALL})
            String flagged,
        @Pattern(regexp = "a") JsonNode notText,
        @Email String email,
        @Email(regexp = ".+@x", flags = Pattern.Flag.CASE_INSENSITIVE) String company) {}

    public record Refused(@Pattern(regexp = "a", flags = Pattern.Flag.COMMENTS) String text) {}

    public static class Methods {
      public void refused(@Pattern(regexp = "a$", flags = Pattern.Flag.MULTILINE) String text) {
        // Only its signature matters.
      }
    }

    @Test
    void match_the_whole_value_in_their_plainest_form() {
      assertSchema(
          schemas.schemaOf(TypeRef.of(Fields.class)).get("properties"),
          """
          {
            "word": {"type": "string", "pattern": "^[a-z]+$"},
            "either": {"type": "string", "pattern": "^(?:a|b)$"},
            "anchored": {"type": "string", "pattern": "^\\\\d{3}$"},
            "dollar": {"type": "string", "pattern": "^^a\\\\$$"},
            "startOnly": {"type": "string", "pattern": "^^a$"},
            "endOnly": {"type": "string", "pattern": "^a$$"},
            "flagged": {"type": "string", "pattern": "^(?is:a.b)$"},
            "notText": {},
            "email": {"type": "string", "format": "email"},
            "company": {"type": "string", "format": "email", "pattern": "^(?i:.+@x)$"}
          }
          """);
    }

    @Test
    void a_flag_without_an_equivalent_is_refused_naming_the_parameter() {
      Methods methods = new Methods();

      assertThatIllegalArgumentException()
          .isThrownBy(() -> parameters(methods, "refused"))
          .withMessage(
              "Cannot describe parameter 'text': The flag MULTILINE on the regular expression"
                  + " \"a$\" has no equivalent in JSON Schema");
    }

    @Test
    void a_flag_without_an_equivalent_is_refused_on_a_field() {
      TypeRef<Refused> type = TypeRef.of(Refused.class);

      assertThatIllegalArgumentException()
          .isThrownBy(() -> schemas.schemaOf(type))
          .withMessageContaining("COMMENTS");
    }
  }

  @Nested
  class Inside_a_parameters_type {

    /** Takes its value type first. */
    public static class ByValue<V, K> extends HashMap<K, V> {
      @Serial private static final long serialVersionUID = 1L;
    }

    /** Fixes its element type, so its own type argument is not its elements'. */
    public static class Tagged<T> extends ArrayList<String> {
      @Serial private static final long serialVersionUID = 1L;
    }

    public static class Texts extends HashMap<String, String> {
      @Serial private static final long serialVersionUID = 1L;
    }

    public enum Color {
      RED,
      GREEN
    }

    public static class Methods {
      public void collections(
          List<@Size(max = 2) String> list,
          Set<@Positive Integer> set,
          List<List<@NotBlank String>> nested,
          Optional<@Size(max = 2) List<@Size(max = 3) String>> optional,
          List<Optional<@Size(max = 2) String>> optionals) {
        // Only its signature matters.
      }

      public void maps(
          Map<@Size(max = 3) String, @Size(max = 2) String> both,
          Map<String, List<@Pattern(regexp = "[a-z]") String>> lists,
          ByValue<@Size(max = 2) String, @Size(max = 3) String> swapped,
          EnumMap<Color, @Max(5) Integer> byColor,
          Map<@Min(1) Integer, String> byNumber) {
        // Only its signature matters.
      }

      public void shared(
          @Size(max = 2) Map<String, String> sized,
          Map<String, @Size(max = 3) String> values,
          Map<String, String> plain,
          List<Map<String, @Size(max = 4) String>> list) {
        // Only its signature matters.
      }

      public void allCopied(
          Map<String, @Size(max = 3) String> first, Map<String, @Size(max = 4) String> second) {
        // Only its signature matters.
      }

      public void ownType(@Size(max = 2) Texts first, Texts second) {
        // Only its signature matters.
      }

      public void unread(
          @Size(max = 2) String[] array,
          List<? extends @Size(max = 2) String> wildcard,
          Tagged<@Size(max = 2) String> tagged,
          List<@Size(max = 2) Object> anything) {
        // Only its signature matters.
      }
    }

    public record Box<T>(T value) {}

    /** The target binds {@code T} to a map, which the declared type doesn't say. */
    public abstract static class Base<T> {
      public void generic(@Size(max = 2) T first, T second, Box<@Size(max = 2) String> box) {
        // Only its signature matters.
      }
    }

    public static class Bound extends Base<Map<String, String>> {}

    private JsonNode properties(String name) {
      return parameters(new Methods(), name).get("properties");
    }

    @Test
    void the_elements_of_a_collection_and_the_value_of_an_optional() {
      assertSchema(
          properties("collections"),
          """
          {
            "list": {"type": "array", "items": {"type": "string", "maxLength": 2}},
            "set": {"type": "array", "items": {"type": "integer", "exclusiveMinimum": 0}},
            "nested": {
              "type": "array",
              "items": {"type": "array", "items": {"type": "string", "minLength": 1}}
            },
            "optional": {
              "type": ["array", "null"],
              "items": {"type": "string", "maxLength": 3},
              "maxItems": 2
            },
            "optionals": {
              "type": "array",
              "items": {"type": ["string", "null"], "maxLength": 2}
            }
          }
          """);
    }

    @Test
    void the_keys_and_values_of_a_map_by_what_they_are() {
      assertSchema(
          properties("maps"),
          """
          {
            "both": {
              "type": "object",
              "propertyNames": {"maxLength": 3},
              "additionalProperties": {"type": "string", "maxLength": 2}
            },
            "lists": {
              "type": "object",
              "additionalProperties": {
                "type": "array", "items": {"type": "string", "pattern": "^[a-z]$"}
              }
            },
            "swapped": {
              "type": "object",
              "propertyNames": {"maxLength": 3},
              "additionalProperties": {"type": "string", "maxLength": 2}
            },
            "byColor": {
              "type": "object", "additionalProperties": {"type": "integer", "maximum": 5}
            },
            "byNumber": {"type": "object", "additionalProperties": {"type": "string"}}
          }
          """);
    }

    @Test
    void a_map_type_used_twice_keeps_each_uses_constraints_apart() {
      assertSchema(
          parameters(new Methods(), "shared"),
          """
          {
            "type": "object",
            "properties": {
              "sized": {
                "type": "object",
                "additionalProperties": {"type": "string"},
                "maxProperties": 2
              },
              "values": {
                "type": "object", "additionalProperties": {"type": "string", "maxLength": 3}
              },
              "plain": {"$ref": "#/$defs/Map(String,String)"},
              "list": {
                "type": "array",
                "items": {
                  "type": "object", "additionalProperties": {"type": "string", "maxLength": 4}
                }
              }
            },
            "$defs": {
              "Map(String,String)": {
                "type": "object", "additionalProperties": {"type": "string"}
              }
            }
          }
          """);
    }

    @Test
    void a_definition_every_use_copied_is_removed() {
      assertThat(parameters(new Methods(), "allCopied").has("$defs")).isFalse();
    }

    @Test
    void a_map_type_of_ones_own_is_copied_too() {
      assertThat(properties("ownType").at("/first/maxProperties").asInt()).isEqualTo(2);
      assertThat(properties("ownType").at("/second/$ref").asString()).endsWith("Texts");
    }

    @Test
    void a_type_variable_or_another_generic_type_is_left_as_it_is() {
      JsonNode properties = parameters(new Bound(), "generic").get("properties");

      assertThat(properties.get("first")).isEqualTo(properties.get("second"));
      assertThat(properties.at("/box/properties/value/type").asString()).isEqualTo("string");
      assertThat(properties.at("/box/properties/value").has("maxLength")).isFalse();
    }

    @Test
    void a_collection_you_describe_without_items_is_left_as_you_describe_it() {
      MethodSchemas own =
          MethodSchemas.builder(mapper)
              .annotations(new JakartaValidationAnnotations())
              .configure(config ->
                  config
                      .forTypesInGeneral()
                      .withCustomDefinitionProvider((type, context) ->
                          type.getErasedType() == List.class
                              ? new CustomDefinition(
                                  mapper.createObjectNode().put("type", "string"), true)
                              : null))
              .build();
      MethodInvoker<JsonNode> invoker =
          MethodInvoker.builder(
                  MethodSchemasTest.method(Methods.class, "collections"),
                  new Methods(),
                  JsonNode.class)
              .resolver(json)
              .build();

      assertSchema(own.parameters(invoker, json).at("/properties/list"), "{\"type\": \"string\"}");
    }

    @Test
    void what_jakarta_validation_does_not_validate_is_not_read() {
      assertSchema(
          properties("unread"),
          """
          {
            "array": {"type": "array", "items": {"type": "string"}, "maxItems": 2},
            "wildcard": {"type": "array", "items": {"type": "string"}},
            "tagged": {"type": "array", "items": {"type": "string"}},
            "anything": {"type": "array", "items": {}}
          }
          """);
    }
  }

  @Nested
  class Byte_arrays {

    public static class Methods {
      public void bytes(
          @Size(min = 2, max = 4) byte[] some,
          @Size(min = 1) byte[] unlimited,
          @Size(max = Integer.MAX_VALUE - 1) byte[] huge) {
        // Only its signature matters.
      }
    }

    @Test
    void sizes_count_the_bytes_and_not_the_characters() {
      assertSchema(
          parameters(new Methods(), "bytes").get("properties"),
          """
          {
            "some": {
              "type": "string", "contentEncoding": "base64", "minLength": 3, "maxLength": 8
            },
            "unlimited": {"type": "string", "contentEncoding": "base64", "minLength": 2},
            "huge": {"type": "string", "contentEncoding": "base64"}
          }
          """);
    }
  }

  @Nested
  class Bounds_of_the_type {

    private static final String LONG =
        """
        {"type": "integer", "minimum": -9223372036854775808, "exclusiveMaximum": 9223372036854775808}
        """;
    private static final String FLOAT =
        """
        {"type": "number", "minimum": -3.4028235E+38, "maximum": 3.4028235E+38}
        """;

    public record Fields(@Positive long id, @Max(5) Long few, @DecimalMax("1.5") float rate) {}

    public static class Methods {
      public void plain(long l, Long boxed, float f, List<Long> list, Map<String, Float> map) {
        // Only its signature matters.
      }

      public void declared(
          @Positive long positive,
          @Max(5) long few,
          @DecimalMax(value = "9", inclusive = false) long below,
          @Schema(minimum = "1", maximum = "9") long openApi,
          @Schema(maximum = "7") byte small,
          List<@Min(1) Long> elements) {
        // Only its signature matters.
      }
    }

    @Test
    void a_long_and_a_float_are_bounded_wherever_they_are() {
      JsonNode properties = parameters(new Methods(), "plain").get("properties");

      assertSchema(properties.get("l"), LONG);
      assertSchema(properties.get("boxed"), LONG);
      assertSchema(properties.get("f"), FLOAT);
      assertSchema(properties.at("/list/items"), LONG);
      assertSchema(properties.at("/map/additionalProperties"), FLOAT);
    }

    @Test
    void a_declared_bound_replaces_the_types_own() {
      assertSchema(
          parameters(new Methods(), "declared").get("properties"),
          """
          {
            "positive": {
              "type": "integer", "exclusiveMinimum": 0, "exclusiveMaximum": 9223372036854775808
            },
            "few": {"type": "integer", "minimum": -9223372036854775808, "maximum": 5},
            "below": {
              "type": "integer", "minimum": -9223372036854775808, "exclusiveMaximum": 9
            },
            "openApi": {"type": "integer", "minimum": 1, "maximum": 9},
            "small": {"type": "integer", "minimum": -128, "maximum": 7},
            "elements": {
              "type": "array",
              "items": {"type": "integer", "minimum": 1, "exclusiveMaximum": 9223372036854775808}
            }
          }
          """);
    }

    @Test
    void a_declared_bound_on_a_field_does_too() {
      assertSchema(
          schemas.schemaOf(TypeRef.of(Fields.class)).get("properties"),
          """
          {
            "id": {"type": "integer", "exclusiveMinimum": 0, "exclusiveMaximum": 9223372036854775808},
            "few": {"type": "integer", "minimum": -9223372036854775808, "maximum": 5},
            "rate": {"type": "number", "minimum": -3.4028235E+38, "maximum": 1.5}
          }
          """);
    }

    @Test
    void only_the_looser_of_two_bounds_is_dropped() {
      ObjectNode schema =
          (ObjectNode)
              mapper.readTree(
                  """
                  {"a": {"minimum": 5, "exclusiveMinimum": 1, "maximum": 5, "exclusiveMaximum": 9},
                   "b": {"minimum": 1, "exclusiveMinimum": 1, "maximum": 9, "exclusiveMaximum": 9},
                   "c": {"minimum": {}, "exclusiveMinimum": 1, "maximum": 1, "exclusiveMaximum": {}}}
                  """);

      SchemaNodes.dropRedundantBounds(schema);

      assertSchema(
          schema,
          """
          {"a": {"minimum": 5, "maximum": 5},
           "b": {"exclusiveMinimum": 1, "exclusiveMaximum": 9},
           "c": {"minimum": {}, "exclusiveMinimum": 1, "maximum": 1, "exclusiveMaximum": {}}}
          """);
    }
  }
}
