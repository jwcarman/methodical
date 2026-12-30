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

import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Negative;
import jakarta.validation.constraints.NegativeOrZero;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The keywords annotations on a method parameter add to its property. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ParameterKeywordsTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
  private final MethodSchemas schemas =
      MethodSchemas.builder(mapper)
          .annotations(new JakartaValidationAnnotations())
          .annotations(new OpenApiAnnotations())
          .build();

  public static class Jakarta {
    public void bounds(
        @Min(2) @Max(9) int whole,
        @DecimalMin("0.5") @DecimalMax("9.5") double inclusive,
        @DecimalMin(value = "0", inclusive = false) @DecimalMax(value = "1", inclusive = false)
            double exclusive,
        @Positive int positive,
        @PositiveOrZero int positiveOrZero,
        @Negative int negative,
        @NegativeOrZero int negativeOrZero) {}

    public void sizes(
        @Size(min = 2, max = 5) String text,
        @Size(min = 1, max = 3) List<String> items,
        @Size(max = 4) Map<String, String> entries,
        @NotEmpty List<String> nonEmpty,
        @NotBlank String nonBlank,
        @NotBlank List<String> blankIsForText,
        @Size(min = 0) String unbounded) {}

    public void patterns(
        @Pattern(regexp = "[a-z]+") String word,
        @Pattern(regexp = "[a-z]+", flags = Pattern.Flag.CASE_INSENSITIVE) String flagged,
        @Email String email,
        @Email(regexp = ".+@example\\.com") String company,
        @Pattern(regexp = "[0-9]+") int notText) {}

    public void required(
        @NotNull String notNull,
        @NotEmpty String notEmpty,
        @NotBlank String notBlank,
        String plain) {}
  }

  public static class Swagger {
    public void text(
        @Schema(
                title = "Title",
                description = "Text",
                example = "hello",
                minLength = 2,
                maxLength = 8,
                format = "slug",
                pattern = "^[a-z-]+$",
                allowableValues = {"a", "b"},
                defaultValue = "a")
            String text) {}

    public void numbers(
        @Schema(
                minimum = "1",
                maximum = "10",
                multipleOf = 0.5,
                example = "2.5",
                defaultValue = "3",
                allowableValues = {"1", "2"})
            double inclusive,
        @Schema(minimum = "0", exclusiveMinimum = true, maximum = "5", exclusiveMaximum = true)
            int exclusive,
        @Schema(minimum = "low", example = "maybe") boolean notNumbers,
        @Schema(example = "true", defaultValue = "false") boolean flag,
        @Schema(example = "\"quoted\"") int quoted,
        @Schema(example = "7") int count,
        @Schema(example = "42") String code) {}

    public void arrays(
        @ArraySchema(
                arraySchema = @Schema(description = "Tags"),
                minItems = 1,
                maxItems = 3,
                uniqueItems = true)
            List<String> tags,
        @ArraySchema List<String> plain) {}

    public void described(
        @Parameter(description = "From @Parameter") String parameter,
        @Parameter(description = "Ignored") @Schema(description = "From @Schema") String both,
        @Parameter String empty) {}

    public void jakartaFirst(
        @Size(max = 4) @Schema(maxLength = 9) String length,
        @Min(1) @Schema(minimum = "7") int bound,
        @Pattern(regexp = "x") @Schema(pattern = "y", format = "f") String pattern) {}
  }

  private ObjectNode properties(Object target, String name) {
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                MethodSchemasTest.method(target.getClass(), name), target, JsonNode.class)
            .resolver(json)
            .build();
    return (ObjectNode) schemas.parameters(invoker, json).get("properties");
  }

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
  class Jakarta_constraints {

    @Test
    void bounds() {
      assertSchema(
          properties(new Jakarta(), "bounds"),
          """
          {
            "whole": {"type": "integer", "minimum": 2, "maximum": 9},
            "inclusive": {"type": "number", "minimum": 0.5, "maximum": 9.5},
            "exclusive": {"type": "number", "exclusiveMinimum": 0, "exclusiveMaximum": 1},
            "positive": {"type": "integer", "exclusiveMinimum": 0},
            "positiveOrZero": {"type": "integer", "minimum": 0},
            "negative": {"type": "integer", "exclusiveMaximum": 0},
            "negativeOrZero": {"type": "integer", "maximum": 0}
          }
          """);
    }

    @Test
    void sizes_by_type() {
      assertSchema(
          properties(new Jakarta(), "sizes"),
          """
          {
            "text": {"type": "string", "minLength": 2, "maxLength": 5},
            "items": {"type": "array", "items": {"type": "string"}, "minItems": 1, "maxItems": 3},
            "entries": {
              "type": "object",
              "additionalProperties": {"type": "string"},
              "maxProperties": 4
            },
            "nonEmpty": {"type": "array", "items": {"type": "string"}, "minItems": 1},
            "nonBlank": {"type": "string", "minLength": 1},
            "blankIsForText": {"type": "array", "items": {"type": "string"}},
            "unbounded": {"type": "string"}
          }
          """);
    }

    @Test
    void patterns_and_emails() {
      assertSchema(
          properties(new Jakarta(), "patterns"),
          """
          {
            "word": {"type": "string", "pattern": "^[a-z]+$"},
            "flagged": {"type": "string", "pattern": "^(?i:[a-z]+)$"},
            "email": {"type": "string", "format": "email"},
            "company": {"type": "string", "format": "email", "pattern": "^.+@example\\\\.com$"},
            "notText": {"type": "integer"}
          }
          """);
    }

    @Test
    void not_null_not_empty_and_not_blank_make_a_parameter_required() {
      assertThat(parameters(new Jakarta(), "required").get("required"))
          .extracting(JsonNode::asString)
          .containsExactly("notNull", "notEmpty", "notBlank");
    }
  }

  @Nested
  class OpenApi_annotations {

    @Test
    void text_keywords() {
      assertSchema(
          properties(new Swagger(), "text"),
          """
          {
            "text": {
              "type": "string",
              "title": "Title",
              "description": "Text",
              "examples": ["hello"],
              "minLength": 2,
              "maxLength": 8,
              "format": "slug",
              "pattern": "^[a-z-]+$",
              "enum": ["a", "b"],
              "default": "a"
            }
          }
          """);
    }

    @Test
    void number_keywords_are_typed() {
      assertSchema(
          properties(new Swagger(), "numbers"),
          """
          {
            "inclusive": {
              "type": "number",
              "minimum": 1,
              "maximum": 10,
              "multipleOf": 0.5,
              "examples": [2.5],
              "default": 3,
              "enum": [1, 2]
            },
            "exclusive": {"type": "integer", "exclusiveMinimum": 0, "exclusiveMaximum": 5},
            "notNumbers": {"type": "boolean", "examples": ["maybe"]},
            "flag": {"type": "boolean", "examples": [true], "default": false},
            "quoted": {"type": "integer", "examples": ["\\"quoted\\""]},
            "count": {"type": "integer", "examples": [7]},
            "code": {"type": "string", "examples": ["42"]}
          }
          """);
    }

    @Test
    void array_keywords() {
      assertSchema(
          properties(new Swagger(), "arrays"),
          """
          {
            "tags": {
              "type": "array",
              "items": {"type": "string"},
              "description": "Tags",
              "minItems": 1,
              "maxItems": 3,
              "uniqueItems": true
            },
            "plain": {"type": "array", "items": {"type": "string"}}
          }
          """);
    }

    @Test
    void descriptions_from_parameter_when_schema_has_none() {
      assertSchema(
          properties(new Swagger(), "described"),
          """
          {
            "parameter": {"type": "string", "description": "From @Parameter"},
            "both": {"type": "string", "description": "From @Schema"},
            "empty": {"type": "string"}
          }
          """);
    }

    @Test
    void a_jakarta_keyword_wins_over_the_same_openapi_keyword() {
      assertSchema(
          properties(new Swagger(), "jakartaFirst"),
          """
          {
            "length": {"type": "string", "maxLength": 4},
            "bound": {"type": "integer", "minimum": 1},
            "pattern": {"type": "string", "pattern": "^x$", "format": "f"}
          }
          """);
    }
  }

  @Test
  void a_library_of_ones_own_adds_its_keywords_and_requirements() {
    AnnotationLibrary internal =
        new AnnotationLibrary() {
          @Override
          public void register(SchemaGeneratorConfigBuilder config) {
            // Nothing for fields.
          }

          @Override
          public void apply(
              java.lang.reflect.AnnotatedElement element, ObjectNode schema, ObjectMapper m) {
            schema.put("x-internal", true);
          }

          @Override
          public boolean requires(java.lang.reflect.Parameter parameter) {
            return parameter.getName().equals("plain");
          }
        };
    MethodSchemas custom = MethodSchemas.builder(mapper).annotations(internal).build();
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                MethodSchemasTest.method(Jakarta.class, "required"), new Jakarta(), JsonNode.class)
            .resolver(json)
            .build();

    ObjectNode schema = custom.parameters(invoker, json);

    assertThat(schema.at("/properties/notNull/x-internal").asBoolean()).isTrue();
    assertThat(schema.get("required")).extracting(JsonNode::asString).containsExactly("plain");
  }
}
