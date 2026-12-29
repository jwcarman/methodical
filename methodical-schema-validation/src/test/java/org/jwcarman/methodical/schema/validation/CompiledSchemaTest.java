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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CompiledSchemaTest {

  private final JsonMapper json = JsonMapper.builder().build();

  private JsonNode tree(String text) {
    return json.readTree(text);
  }

  private CompiledSchema compile(String schema) {
    return CompiledSchema.compile(tree(schema));
  }

  @Nested
  class Compiling {

    @Test
    void a_pattern_the_jdk_cannot_compile_is_rejected_naming_it() {
      assertThatThrownBy(() -> compile("{\"type\": \"string\", \"pattern\": \"[a-\"}"))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("[a-");
    }

    @Test
    void a_reference_to_a_missing_definition_is_rejected() {
      assertThatThrownBy(() -> compile("{\"$ref\": \"#/$defs/nowhere\"}"))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageStartingWith("the validator rejects the schema");
    }

    @Test
    void a_file_reference_is_rejected() {
      assertThatThrownBy(() -> compile("{\"$ref\": \"file:///etc/passwd\"}"))
          .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void an_unknown_keyword_is_an_annotation() {
      CompiledSchema validator =
          compile("{\"type\": \"string\", \"x-vendor\": \"Region\", \"x-other\": 1}");

      assertThat(validator.validate(tree("\"east\""))).isEmpty();
    }

    @Test
    void local_definitions_resolve() {
      CompiledSchema validator =
          compile(
              "{\"$defs\": {\"n\": {\"type\": \"integer\"}},"
                  + " \"properties\": {\"a\": {\"$ref\": \"#/$defs/n\"}}}");

      assertThat(validator.validate(tree("{\"a\": 1}"))).isEmpty();
      assertThat(validator.validate(tree("{\"a\": \"x\"}")))
          .containsExactly(new SchemaViolation("/a", "string found, integer expected"));
    }
  }

  @Nested
  class Violations {

    @Test
    void a_valid_value_has_none() {
      assertThat(compile("{\"type\": \"string\"}").validate(tree("\"ok\""))).isEmpty();
    }

    @Test
    void a_root_violation_has_the_empty_pointer() {
      assertThat(compile("{\"type\": \"string\"}").validate(tree("1")))
          .containsExactly(new SchemaViolation("", "integer found, string expected"));
    }

    @Test
    void a_missing_property_is_named_in_the_pointer_escaped() {
      List<SchemaViolation> violations =
          compile("{\"type\": \"object\", \"required\": [\"a/b~c\"]}").validate(tree("{}"));

      assertThat(violations)
          .singleElement()
          .extracting(SchemaViolation::pointer)
          .isEqualTo("/a~1b~0c");
    }

    @Test
    void an_unexpected_property_is_named_in_the_pointer() {
      List<SchemaViolation> violations =
          compile("{\"type\": \"object\", \"additionalProperties\": false}")
              .validate(tree("{\"extra\": 1}"));

      assertThat(violations)
          .singleElement()
          .extracting(SchemaViolation::pointer)
          .isEqualTo("/extra");
    }

    @Test
    void formats_are_asserted() {
      CompiledSchema validator = compile("{\"type\": \"string\", \"format\": \"email\"}");

      assertThat(validator.validate(tree("\"a@example.com\""))).isEmpty();
      assertThat(validator.validate(tree("\"not an email\""))).hasSize(1);
    }

    @Test
    void messages_are_english_whatever_the_default_locale() {
      Locale original = Locale.getDefault();
      Locale.setDefault(Locale.GERMAN);
      try {
        assertThat(compile("{\"type\": \"string\"}").validate(tree("1")))
            .extracting(SchemaViolation::message)
            .containsExactly("integer found, string expected");
      } finally {
        Locale.setDefault(original);
      }
    }

    @Test
    void the_const_alternatives_of_a_failed_one_of_are_left_out() {
      CompiledSchema validator =
          compile(
              "{\"type\": \"object\", \"properties\": {\"city\": {\"type\": \"string\", \"oneOf\": ["
                  + "{\"const\": \"cle\", \"title\": \"Cleveland\"},"
                  + "{\"const\": \"cin\", \"title\": \"Cincinnati\"}]}}}");

      List<SchemaViolation> violations = validator.validate(tree("{\"city\": \"Cleveland\"}"));

      assertThat(violations)
          .singleElement()
          .satisfies(violation -> {
            assertThat(violation.pointer()).isEqualTo("/city");
            assertThat(violation.message()).contains("one and only one schema");
          });
    }

    @Test
    void a_const_mismatch_outside_the_failed_alternatives_is_kept() {
      CompiledSchema validator =
          compile(
              "{\"type\": \"object\", \"properties\": {"
                  + "\"city\": {\"oneOf\": [{\"const\": \"cle\"}, {\"const\": \"cin\"}]},"
                  + "\"kind\": {\"const\": \"town\"}}}");

      List<SchemaViolation> violations =
          validator.validate(tree("{\"city\": \"x\", \"kind\": \"city\"}"));

      assertThat(violations)
          .extracting(SchemaViolation::pointer)
          .containsExactlyInAnyOrder("/city", "/kind");
    }

    @Test
    void other_errors_under_an_alternative_are_kept() {
      CompiledSchema validator =
          compile("{\"anyOf\": [{\"type\": \"integer\"}, {\"type\": \"boolean\"}]}");

      assertThat(validator.validate(tree("\"x\""))).hasSizeGreaterThan(1);
    }

    @Test
    void non_finite_numbers_are_rejected() {
      JsonNode huge = tree("1e400");
      String applicators =
          "{\"allOf\": [{\"anyOf\": [{\"$ref\": \"#/$defs/n\"}]}],"
              + " \"$defs\": {\"n\": {\"type\": \"number\"}}}";

      for (String schema :
          List.of(
              "{\"type\": \"number\"}",
              "{\"type\": [\"number\", \"null\"]}",
              "{}",
              applicators,
              "{\"if\": {\"type\": \"number\"}, \"then\": true, \"else\": false}")) {
        assertThat(compile(schema).validate(huge))
            .as(schema)
            .contains(new SchemaViolation("", CompiledSchema.OUT_OF_RANGE));
      }
      assertThat(compile("{}").validate(tree("{\"a\": [1, -1e400], \"b~/\": 1e999}")))
          .containsExactlyInAnyOrder(
              new SchemaViolation("/a/1", CompiledSchema.OUT_OF_RANGE),
              new SchemaViolation("/b~0~1", CompiledSchema.OUT_OF_RANGE));
      assertThat(compile("{\"type\": \"string\"}").validate(huge))
          .containsExactly(new SchemaViolation("", CompiledSchema.OUT_OF_RANGE));
      assertThat(compile("{\"type\": \"number\"}").validate(tree("1e300"))).isEmpty();
    }

    @Test
    void a_number_the_library_cannot_compare_is_out_of_range() {
      assertThat(
              compile("{\"type\": \"integer\", \"maximum\": 9223372036854775807}")
                  .validate(tree("1e19")))
          .containsExactly(new SchemaViolation("", CompiledSchema.OUT_OF_RANGE));
    }

    @Test
    void a_decimal_past_a_double_is_out_of_range() {
      JsonNode decimal = JsonNodeFactory.instance.numberNode(new BigDecimal("1e400"));

      assertThat(compile("{}").validate(decimal))
          .containsExactly(new SchemaViolation("", CompiledSchema.OUT_OF_RANGE));
    }

    @Test
    void other_violations_of_a_non_finite_number_are_kept() {
      assertThat(compile("{\"const\": 1}").validate(tree("1e400")))
          .extracting(SchemaViolation::message)
          .containsExactly("must be the constant value '1'", CompiledSchema.OUT_OF_RANGE);
    }

    @Test
    void the_other_errors_of_a_failed_one_of_are_kept() {
      assertThat(
              compile("{\"oneOf\": [{\"type\": \"integer\"}, {\"type\": \"boolean\"}]}")
                  .validate(tree("\"x\"")))
          .extracting(SchemaViolation::message)
          .containsExactly(
              "must be valid to one and only one schema, but 0 are valid",
              "string found, integer expected",
              "string found, boolean expected");
    }

    @Test
    void a_const_outside_any_alternative_is_kept() {
      assertThat(compile("{\"const\": 1}").validate(tree("2"))).hasSize(1);
    }
  }

  @Nested
  class Patterns {

    @Test
    void a_pattern_is_found_anywhere_in_the_value() {
      CompiledSchema validator = compile("{\"type\": \"string\", \"pattern\": \"b+\"}");

      assertThat(validator.validate(tree("\"abbc\""))).isEmpty();
      assertThat(validator.validate(tree("\"ac\"")))
          .extracting(SchemaViolation::message)
          .containsExactly("does not match the regex pattern b+");
    }

    @Test
    void an_invalid_client_regex_is_a_violation() {
      CompiledSchema validator = compile("{\"type\": \"string\", \"format\": \"regex\"}");

      assertThat(validator.validate(tree("\"(\"")))
          .singleElement()
          .extracting(SchemaViolation::message)
          .asString()
          .contains("regex");
      assertThat(validator.validate(tree("\"^[a-z]+$\""))).isEmpty();
    }
  }

  @Nested
  class Bounds {

    @Test
    void a_huge_failing_array_stops_early_and_says_so() {
      CompiledSchema validator =
          compile(
              "{\"type\": \"object\", \"properties\": {\"x\": {\"type\": \"array\","
                  + " \"items\": {\"type\": \"string\"}}}}");
      // 2,000,000 wrong-typed items: about 4 MB of JSON, under the 4 MiB a typical request cap.
      StringBuilder text = new StringBuilder("{\"x\":[1");
      text.append(",1".repeat(1_999_999)).append("]}");
      JsonNode huge = tree(text.toString());

      long start = System.nanoTime();
      List<SchemaViolation> violations = validator.validate(huge);
      Duration took = Duration.ofNanos(System.nanoTime() - start);

      assertThat(took).isLessThan(Duration.ofSeconds(10));
      assertThat(violations)
          .hasSize(CompiledSchema.MAX_ERRORS + 1)
          .startsWith(
              new SchemaViolation("", CompiledSchema.TOO_MANY),
              new SchemaViolation("/x/0", "integer found, string expected"));
      assertThat(SchemaViolationException.describe(violations))
          .startsWith("(root): " + CompiledSchema.TOO_MANY)
          .endsWith(
              "…and "
                  + (CompiledSchema.MAX_ERRORS + 1 - SchemaViolationException.MAX_LINES)
                  + " more");
    }

    @Test
    void a_branch_that_fails_past_the_bound_stops_the_call() {
      CompiledSchema validator =
          compile(
              "{\"anyOf\": [{\"type\": \"array\", \"items\": {\"type\": \"string\"}},"
                  + " {\"type\": \"null\"}]}");
      ArrayNode huge = json.createArrayNode();
      for (int i = 0; i < 200_000; i++) {
        huge.add(1);
      }

      assertThat(validator.validate(huge))
          .containsExactly(new SchemaViolation("", CompiledSchema.TOO_MANY));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{\"type\": \"array\", \"items\": {\"anyOf\": [{\"type\": \"string\"}, {\"type\": \"integer\"}]}}",
          "{\"type\": \"array\", \"items\": {\"oneOf\": [{\"type\": \"string\"}, {\"type\": \"integer\"}]}}",
          "{\"type\": \"array\", \"items\": {\"not\": {\"type\": \"string\"}}}",
          "{\"type\": \"array\", \"items\": {\"if\": {\"type\": \"string\"}, \"then\": true}}",
          "{\"anyOf\": [{\"type\": \"null\"}, {\"type\": \"array\", \"items\": {\"type\": \"integer\"}}]}"
        })
    void a_large_valid_value_whose_branches_fail_is_still_valid(String schema) {
      ArrayNode many = json.createArrayNode();
      for (int i = 0; i < 3 * CompiledSchema.MAX_ERRORS; i++) {
        many.add(i);
      }

      assertThat(compile(schema).validate(many)).isEmpty();
    }

    @Test
    void branches_that_fail_over_and_over_stop_the_call_in_bounded_time() {
      // 40 alternatives that fail for every item before the last one matches: 39 discarded
      // errors per item, 1.56M in all, past the total bound although the value is valid.
      StringBuilder alternatives = new StringBuilder();
      for (int i = 0; i < 39; i++) {
        alternatives.append("{\"const\": ").append(-1 - i).append("}, ");
      }
      CompiledSchema validator =
          compile(
              "{\"type\": \"array\", \"items\": {\"anyOf\": ["
                  + alternatives
                  + "{\"type\": \"integer\"}]}}");
      ArrayNode many = json.createArrayNode();
      for (int i = 0; i < 40_000; i++) {
        many.add(i);
      }

      long start = System.nanoTime();
      List<SchemaViolation> violations = validator.validate(many);
      Duration took = Duration.ofNanos(System.nanoTime() - start);

      assertThat(took).isLessThan(Duration.ofSeconds(10));
      assertThat(violations).containsExactly(new SchemaViolation("", CompiledSchema.TOO_MANY));
    }

    @Test
    void failed_alternatives_appended_to_the_call_list_are_bounded() {
      // Each item fails both branches of a oneOf, which appends their errors to the call's list
      // without addError; the list is still held to the bound.
      CompiledSchema validator =
          compile(
              "{\"type\": \"array\", \"items\": {\"oneOf\": [{\"type\": \"string\"},"
                  + " {\"type\": \"boolean\"}]}}");
      ArrayNode many = json.createArrayNode();
      for (int i = 0; i < 2_000_000; i++) {
        many.add(i);
      }

      long start = System.nanoTime();
      List<SchemaViolation> violations = validator.validate(many);
      Duration took = Duration.ofNanos(System.nanoTime() - start);

      assertThat(took).isLessThan(Duration.ofSeconds(10));
      assertThat(violations)
          .hasSizeLessThanOrEqualTo(CompiledSchema.MAX_ERRORS + 1)
          .startsWith(new SchemaViolation("", CompiledSchema.TOO_MANY));
    }

    @Test
    void leaving_out_alternative_noise_stays_fast_with_many_alternatives() {
      // 2,400 properties, each a failed oneOf of three consts: 9,600 errors under 2,400
      // distinct alternatives.
      StringBuilder properties = new StringBuilder();
      ObjectNode value = json.createObjectNode();
      for (int i = 0; i < 2_400; i++) {
        if (i > 0) {
          properties.append(", ");
        }
        properties
            .append("\"p")
            .append(i)
            .append(
                "\": {\"oneOf\": [{\"const\": \"a\"}, {\"const\": \"b\"}, {\"const\": \"c\"}]}");
        value.put("p" + i, "z");
      }
      CompiledSchema validator = compile("{\"properties\": {" + properties + "}}");

      long start = System.nanoTime();
      List<SchemaViolation> violations = validator.validate(value);
      Duration took = Duration.ofNanos(System.nanoTime() - start);

      assertThat(took).isLessThan(Duration.ofSeconds(5));
      assertThat(violations)
          .hasSize(2_400)
          .extracting(SchemaViolation::message)
          .allMatch(message -> !message.contains("constant"));
    }

    @Test
    void just_under_the_bound_everything_is_listed() {
      CompiledSchema validator =
          compile("{\"type\": \"array\", \"items\": {\"type\": \"string\"}}");
      ArrayNode many = json.createArrayNode();
      for (int i = 0; i < CompiledSchema.MAX_ERRORS; i++) {
        many.add(1);
      }

      assertThat(validator.validate(many))
          .hasSize(CompiledSchema.MAX_ERRORS)
          .doesNotContain(new SchemaViolation("", CompiledSchema.TOO_MANY));
    }

    @Test
    void out_of_range_numbers_inside_an_object_are_listed_up_to_the_bound() {
      ArrayNode huge = json.createArrayNode();
      JsonNode infinite = tree("1e400");
      for (int i = 0; i < CompiledSchema.MAX_ERRORS + 5; i++) {
        huge.add(infinite);
      }
      ObjectNode value = json.createObjectNode();
      value.set("a", huge);
      value.set("b", infinite);

      assertThat(compile("{}").validate(value))
          .hasSize(CompiledSchema.MAX_ERRORS + 1)
          .startsWith(
              new SchemaViolation("", CompiledSchema.TOO_MANY),
              new SchemaViolation("/a/0", CompiledSchema.OUT_OF_RANGE))
          .doesNotContain(new SchemaViolation("/b", CompiledSchema.OUT_OF_RANGE));
    }

    @Test
    void long_pointers_stop_the_call_at_the_text_bound() {
      // Out-of-range numbers under a 100,000-character property name: each pointer is huge, so
      // the text bound stops the call long before the count bound.
      ObjectNode inner = json.createObjectNode();
      JsonNode infinite = tree("1e400");
      for (int i = 0; i < 100; i++) {
        inner.set("n" + i, infinite);
      }
      ObjectNode value = json.createObjectNode();
      value.set("k".repeat(100_000), inner);

      List<SchemaViolation> violations = compile("{}").validate(value);

      assertThat(violations)
          .hasSizeLessThan(12)
          .first()
          .isEqualTo(new SchemaViolation("", CompiledSchema.TOO_MANY));
      assertThat(violations.stream().mapToInt(v -> v.pointer().length()).sum())
          .isLessThanOrEqualTo(CompiledSchema.MAX_TEXT);
    }

    @Test
    void exactly_the_text_bound_is_listed() {
      int fits = CompiledSchema.MAX_TEXT - CompiledSchema.OUT_OF_RANGE.length() - 1;
      JsonNode infinite = tree("1e400");

      assertThat(compile("{}").validate(json.createObjectNode().set("k".repeat(fits), infinite)))
          .containsExactly(
              new SchemaViolation("/" + "k".repeat(fits), CompiledSchema.OUT_OF_RANGE));
      assertThat(
              compile("{}").validate(json.createObjectNode().set("k".repeat(fits + 1), infinite)))
          .containsExactly(new SchemaViolation("", CompiledSchema.TOO_MANY));
    }

    @Test
    void long_messages_stop_the_call_at_the_text_bound() {
      // Each wrong property name is quoted in its message.
      ObjectNode value = json.createObjectNode();
      for (int i = 0; i < 100; i++) {
        value.put(i + "k".repeat(100_000), 1);
      }

      List<SchemaViolation> violations =
          compile("{\"propertyNames\": {\"maxLength\": 3}}").validate(value);

      assertThat(violations)
          .hasSizeLessThan(12)
          .first()
          .isEqualTo(new SchemaViolation("", CompiledSchema.TOO_MANY));
    }

    @Test
    void out_of_range_numbers_are_listed_up_to_the_bound() {
      ArrayNode huge = json.createArrayNode();
      JsonNode infinite = tree("1e400");
      for (int i = 0; i < CompiledSchema.MAX_ERRORS + 5; i++) {
        huge.add(infinite);
      }

      assertThat(compile("{}").validate(huge))
          .hasSize(CompiledSchema.MAX_ERRORS + 1)
          .startsWith(
              new SchemaViolation("", CompiledSchema.TOO_MANY),
              new SchemaViolation("/0", CompiledSchema.OUT_OF_RANGE));
    }
  }
}
