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
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.OverridesAttribute;
import jakarta.validation.Payload;
import jakarta.validation.constraints.AssertFalse;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.Serial;
import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.AnnotatedElement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.zip.Inflater;
import org.hibernate.validator.constraints.CompositionType;
import org.hibernate.validator.constraints.ConstraintComposition;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** A constraint is written as the keywords that enforce it, or refused. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UnenforcedConstraintsTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
  private final MethodSchemas schemas =
      MethodSchemas.builder(mapper).annotations(new JakartaValidationAnnotations()).build();
  private final MethodSchemas lenient =
      MethodSchemas.builder(mapper)
          .annotations(JakartaValidationAnnotations.enforcedElsewhere())
          .build();

  private MethodInvoker<JsonNode> invoker(Object target, String method) {
    return MethodInvoker.builder(
            MethodSchemasTest.method(target.getClass(), method), target, JsonNode.class)
        .resolver(json)
        .build();
  }

  private JsonNode parameter(MethodSchemas schemas, Object target, String method) {
    return schemas.parameters(invoker(target, method), json).at("/properties/value");
  }

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  /** Composed of others alone. */
  @NotNull
  @Pattern(regexp = "[A-Z]+")
  @Pattern(regexp = ".{3}")
  @Constraint(validatedBy = {})
  @Target({ElementType.FIELD, ElementType.PARAMETER})
  @Retention(RetentionPolicy.RUNTIME)
  public @interface Sku {
    String message() default "";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
  }

  /** Composed of others, and checking something of its own. */
  @Size(max = 3)
  @Constraint(validatedBy = CheckedValidator.class)
  @Retention(RetentionPolicy.RUNTIME)
  public @interface Checked {
    String message() default "";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
  }

  public static class CheckedValidator implements ConstraintValidator<Checked, Object> {
    @Override
    public boolean isValid(Object value, ConstraintValidatorContext context) {
      return true;
    }
  }

  /** Sets an attribute of its part. */
  @Size(max = 3)
  @Constraint(validatedBy = {})
  @Retention(RetentionPolicy.RUNTIME)
  public @interface AtMost {
    @OverridesAttribute(constraint = Size.class, name = "max")
    int value();

    String message() default "";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
  }

  /** Holds when either part does. */
  @Size(max = 3)
  @Pattern(regexp = "x+")
  @ConstraintComposition(CompositionType.OR)
  @Constraint(validatedBy = {})
  @Retention(RetentionPolicy.RUNTIME)
  public @interface Either {
    String message() default "";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
  }

  /** Not a constraint, though it holds annotations. */
  @Retention(RetentionPolicy.RUNTIME)
  public @interface Tags {
    Deprecated[] value();
  }

  @Nested
  class Written {

    public record Fields(
        @Digits(integer = 2, fraction = 2) BigDecimal price,
        @Digits(integer = 3, fraction = 0) int count,
        @Digits(integer = 400, fraction = 400) BigDecimal huge,
        @AssertTrue boolean accepted,
        @AssertFalse @Nullable Boolean refused,
        @Pattern(regexp = "[a-z]+") @Pattern(regexp = ".{2}") @Pattern(regexp = "a.") String two,
        @Pattern(regexp = "[a-z]+") @Email(regexp = ".+@x") String mail,
        @NotBlank @Pattern(regexp = "[ a-z]*") String word,
        @Min(5) @Min(3) @Max(7) @Max(9) int narrow,
        @DecimalMax("5") @DecimalMax(value = "4", inclusive = false) double below,
        @Sku String sku,
        @NotNull Object anything,
        @NotNull JsonNode json,
        @Tags({}) String tagged) {}

    /** The same, on parameters. */
    public static class Methods {
      public void all(
          @Digits(integer = 2, fraction = 2) BigDecimal price,
          @Digits(integer = 3, fraction = 0) int count,
          @Digits(integer = 400, fraction = 400) BigDecimal huge,
          @AssertTrue boolean accepted,
          @AssertFalse @Nullable Boolean refused,
          @Pattern(regexp = "[a-z]+") @Pattern(regexp = ".{2}") @Pattern(regexp = "a.") String two,
          @Pattern(regexp = "[a-z]+") @Email(regexp = ".+@x") String mail,
          @NotBlank @Pattern(regexp = "[ a-z]*") String word,
          @Min(5) @Min(3) @Max(7) @Max(9) int narrow,
          @DecimalMax("5") @DecimalMax(value = "4", inclusive = false) double below,
          @Sku String sku,
          @NotNull Object anything,
          @NotNull JsonNode json,
          @Tags({}) String tagged) {
        // Only its signature matters.
      }
    }

    @Test
    void as_the_keywords_that_enforce_them() {
      JsonNode properties = schemas.schemaOf(TypeRef.of(Fields.class)).get("properties");

      assertSchema(
          properties,
          """
          {
            "price": {
              "type": "number",
              "exclusiveMinimum": -100, "exclusiveMaximum": 100, "multipleOf": 0.01
            },
            "count": {"type": "integer", "exclusiveMinimum": -1000, "exclusiveMaximum": 1000},
            "huge": {"type": "number"},
            "accepted": {"type": "boolean", "const": true},
            "refused": {"type": ["boolean", "null"], "enum": [false, null]},
            "two": {
              "type": "string", "pattern": "^[a-z]+$",
              "allOf": [{"pattern": "^.{2}$"}, {"pattern": "^a.$"}]
            },
            "mail": {
              "type": "string", "format": "email",
              "pattern": "^[a-z]+$", "allOf": [{"pattern": "^.+@x$"}]
            },
            "word": {
              "type": "string", "minLength": 1, "pattern": "^[ a-z]*$",
              "allOf": [
                {"pattern": "[^\\\\t-\\\\r\\\\x1c-\\\\x20\\\\u1680\\\\u2000-\\\\u2006\\\\u2008-\\\\u200a\\\\u2028\\\\u2029\\\\u205f\\\\u3000]"}
              ]
            },
            "narrow": {"type": "integer", "minimum": 5, "maximum": 7},
            "below": {"type": "number", "exclusiveMaximum": 4},
            "sku": {
              "type": "string", "pattern": "^[A-Z]+$", "allOf": [{"pattern": "^.{3}$"}]
            },
            "anything": {"not": {"type": "null"}},
            "json": {},
            "tagged": {"type": "string"}
          }
          """);
    }

    public static class OnAGetter {
      private String text;

      @NotBlank
      public String getText() {
        return text;
      }

      public void setText(String text) {
        this.text = text;
      }
    }

    @Test
    void as_required_on_a_getter() {
      assertThat(schemas.schemaOf(TypeRef.of(OnAGetter.class)).get("required"))
          .extracting(JsonNode::asString)
          .containsExactly("text");
    }

    public static class Setter {
      private String text;

      public String getText() {
        return text;
      }

      public void setText(@NotNull @Size(max = 2) String text) {
        this.text = text;
      }
    }

    public static class Creator {
      private final String text;
      private final List<@Max(10) Integer> counts;
      private final List<@Max(20) Integer> others;

      @JsonCreator
      Creator(
          @JsonProperty("text") @NotNull @Size(max = 2) String text,
          @JsonProperty("counts") List<@Max(20) Integer> counts,
          @JsonProperty("others") List<@Max(10) Integer> others) {
        this.text = text;
        this.counts = counts;
        this.others = others;
      }

      public String getText() {
        return text;
      }

      public List<@Max(30) Integer> getCounts() {
        return counts;
      }

      public List<Integer> getOthers() {
        return others;
      }
    }

    /** A constraint that can only be on a parameter, so the component's field lacks it. */
    @Size(max = 2)
    @Constraint(validatedBy = {})
    @Target(ElementType.PARAMETER)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface OnParameters {
      String message() default "";

      Class<?>[] groups() default {};

      Class<? extends Payload>[] payload() default {};
    }

    public record Component(@OnParameters String text) {}

    @Test
    void on_the_parameter_a_property_is_read_to() {
      assertSchema(
          schemas.schemaOf(TypeRef.of(Setter.class)),
          """
          {
            "type": "object",
            "properties": {"text": {"type": "string", "maxLength": 2}},
            "required": ["text"]
          }
          """);
      assertSchema(
          schemas.schemaOf(TypeRef.of(Creator.class)),
          """
          {
            "type": "object",
            "properties": {
              "counts": {"type": "array", "items": {"type": "integer", "maximum": 10}},
              "others": {"type": "array", "items": {"type": "integer", "maximum": 10}},
              "text": {"type": "string", "maxLength": 2}
            },
            "required": ["text"]
          }
          """);
      assertSchema(
          schemas.schemaOf(TypeRef.of(Component.class)).at("/properties/text"),
          "{\"type\": \"string\", \"maxLength\": 2}");
    }

    public static class Keys {
      private final Map<@Size(max = 3) String, Integer> tight;
      private final Map<@Size(max = 5) String, Integer> loose;

      @JsonCreator
      Keys(
          @JsonProperty("tight") Map<@Size(min = 1, max = 5) String, Integer> tight,
          @JsonProperty("loose") Map<@Size(max = 3) String, Integer> loose) {
        this.tight = tight;
        this.loose = loose;
      }

      public Map<@Pattern(regexp = "[a-z]*") String, Integer> getTight() {
        return tight;
      }

      public Map<String, Integer> getLoose() {
        return loose;
      }
    }

    @Test
    void on_a_maps_keys_wherever_each_is_written() {
      JsonNode properties = schemas.schemaOf(TypeRef.of(Keys.class)).get("properties");

      assertSchema(
          properties.at("/tight/propertyNames"),
          "{\"minLength\": 1, \"maxLength\": 3, \"pattern\": \"^[a-z]*$\"}");
      assertSchema(properties.at("/loose/propertyNames"), "{\"maxLength\": 3}");
    }

    public static class Inputs {
      public Setter read() {
        return new Setter();
      }
    }

    @Test
    void but_not_on_a_result_which_is_not_read() {
      assertThat(schemas.returns(invoker(new Inputs(), "read")))
          .hasValueSatisfying(result ->
              assertSchema(
                  result,
                  "{\"type\": \"object\", \"properties\": {\"text\": {\"type\": \"string\"}}}"));
    }

    public record Large(@Digits(integer = 308, fraction = 308) BigDecimal value) {}

    @Test
    void digits_up_to_the_most_a_json_number_is_held_with() {
      JsonNode value = schemas.schemaOf(TypeRef.of(Large.class)).at("/properties/value");

      assertThat(value.get("exclusiveMinimum").decimalValue()).isEqualByComparingTo("-1E308");
      assertThat(value.get("exclusiveMaximum").decimalValue()).isEqualByComparingTo("1E308");
      assertThat(value.get("multipleOf").decimalValue()).isEqualByComparingTo("1E-308");
    }

    @Test
    void on_a_parameter_as_on_a_field() {
      ObjectNode fields = schemas.schemaOf(TypeRef.of(Fields.class));
      ObjectNode parameters = schemas.parameters(invoker(new Methods(), "all"), json);
      // Null is added to a parameter's schema last, so it is written another way.
      ((ObjectNode) fields.get("properties")).remove("refused");
      JsonNode refused = ((ObjectNode) parameters.get("properties")).remove("refused");

      assertSchema(parameters.get("properties"), fields.get("properties").toString());
      assertSchema(
          refused,
          "{\"anyOf\": [{\"type\": \"boolean\", \"const\": false}, {\"type\": \"null\"}]}");
      assertThat(fields.get("required"))
          .extracting(JsonNode::asString)
          .contains("word", "sku", "anything", "json")
          .doesNotContain("price", "two", "mail");
      assertThat(parameters.get("required"))
          .extracting(JsonNode::asString)
          .contains("word", "sku", "anything", "json")
          .doesNotContain("price", "two", "mail");
    }

    @Test
    void not_blank_as_a_pattern_for_what_java_calls_whitespace() {
      String pattern =
          schemas
              .schemaOf(TypeRef.of(Fields.class))
              .at("/properties/word/allOf/0/pattern")
              .asString();
      java.util.regex.Pattern notBlank = java.util.regex.Pattern.compile(pattern);

      assertThat(IntStream.rangeClosed(0, Character.MAX_CODE_POINT))
          .isNotEmpty()
          .allSatisfy(character ->
              assertThat(notBlank.matcher(Character.toString(character)).find())
                  .isEqualTo(!Character.isWhitespace(character)));
    }

    public static class Results {
      @Size(max = 2)
      public List<@Size(max = 3) String> names() {
        return List.of();
      }

      @Size(max = 2)
      public List<String> sized() {
        return List.of();
      }

      public List<? extends @Size(max = 3) String> wildcard() {
        return List.of();
      }

      @Size(max = 2)
      public List<@Past LocalDate> dates() {
        return List.of();
      }
    }

    @Test
    void on_a_methods_result() {
      assertThat(schemas.returns(invoker(new Results(), "names")))
          .hasValueSatisfying(result ->
              assertSchema(
                  result,
                  """
                  {"type": "array", "maxItems": 2, "items": {"type": "string", "maxLength": 3}}
                  """));
    }

    @Test
    void but_not_on_a_result_described_as_another_type() {
      MethodSchemas mapped =
          MethodSchemas.builder(mapper)
              .annotations(new JakartaValidationAnnotations())
              .returnType(_ -> TypeRef.of(String.class))
              .build();

      assertThat(mapped.returns(invoker(new Results(), "sized")))
          .hasValueSatisfying(result -> assertSchema(result, "{\"type\": \"string\"}"));
    }

    @Test
    void or_refused_on_a_methods_result() {
      MethodInvoker<JsonNode> invoker = invoker(new Results(), "wildcard");

      assertThatIllegalArgumentException()
          .isThrownBy(() -> schemas.returns(invoker))
          .withMessageStartingWith("Cannot describe the result of ")
          .withMessageContaining("wildcard()")
          .withMessageContaining("@Size is where a JSON Schema can't express it");
    }

    @Test
    void or_refused_inside_a_result_described_as_another_type() {
      UnaryOperator<TypeRef<?>> text = _ -> TypeRef.of(String.class);
      MethodSchemas mapped =
          MethodSchemas.builder(mapper)
              .annotations(new JakartaValidationAnnotations())
              .returnType(text)
              .build();
      MethodInvoker<JsonNode> invoker = invoker(new Results(), "dates");

      assertThatIllegalArgumentException()
          .isThrownBy(() -> mapped.returns(invoker))
          .withMessageContaining("@Past");
    }
  }

  @Nested
  class Refused {

    public record Box<T>(T content) {}

    public static class Methods {
      public void past(@Past LocalDate value) {
        // Only its signature matters.
      }

      public void sizeOfAnything(@Size(max = 1) Object value) {
        // Only its signature matters.
      }

      public void sizeOfABean(@Size(max = 1) Box<String> value) {
        // Only its signature matters.
      }

      public void minOfText(@Min(5) String value) {
        // Only its signature matters.
      }

      public void maxOfText(@Max(5) String value) {
        // Only its signature matters.
      }

      public void digitsOfText(@Digits(integer = 1, fraction = 1) String value) {
        // Only its signature matters.
      }

      public void trueText(@AssertTrue String value) {
        // Only its signature matters.
      }

      public void patternOfANumber(@Pattern(regexp = "a") int value) {
        // Only its signature matters.
      }

      public void emailOfANumber(@Email int value) {
        // Only its signature matters.
      }

      public void blankList(@NotBlank List<String> value) {
        // Only its signature matters.
      }

      public void checked(@Checked String value) {
        // Only its signature matters.
      }

      public void atMost(@AtMost(2) String value) {
        // Only its signature matters.
      }

      public void either(@Either String value) {
        // Only its signature matters.
      }

      public void brackets(String @Size(max = 1) [] value) {
        // Only its signature matters.
      }

      public void element(List<@Size(max = 1) String[]> value) {
        // Only its signature matters.
      }

      public void repeated(List<@Size(max = 1) String @Size(max = 1) []> value) {
        // Only its signature matters.
      }

      public void grid(@Size(max = 1) String @Size(max = 2) [][] value) {
        // Only its signature matters.
      }

      public void wildcard(List<? extends @Size(max = 1) String> value) {
        // Only its signature matters.
      }

      public void lower(List<? super @Size(max = 1) String> value) {
        // Only its signature matters.
      }

      public void key(Map<@Positive Integer, String> value) {
        // Only its signature matters.
      }

      public void argument(Box<@Size(max = 1) String> value) {
        // Only its signature matters.
      }

      public void deepArgument(List<Box<@Size(max = 1) String>> value) {
        // Only its signature matters.
      }
    }

    @ParameterizedTest
    @CsvSource({
      "past, Past, has no equivalent",
      "sizeOfAnything, Size, has no equivalent",
      "sizeOfABean, Size, has no equivalent",
      "minOfText, Min, has no equivalent",
      "maxOfText, Max, has no equivalent",
      "digitsOfText, Digits, has no equivalent",
      "trueText, AssertTrue, has no equivalent",
      "patternOfANumber, Pattern, has no equivalent",
      "emailOfANumber, Email, has no equivalent",
      "blankList, NotBlank, has no equivalent",
      "checked, Checked, has no equivalent",
      "atMost, AtMost, has no equivalent",
      "either, Either, has no equivalent",
      "brackets, Size, is where",
      "element, Size, is where",
      "repeated, Size, is where",
      "grid, Size, is where",
      "wildcard, Size, is where",
      "lower, Size, is where",
      "key, Positive, is where",
      "argument, Size, is where",
      "deepArgument, Size, is where"
    })
    void on_a_parameter_unless_enforced_elsewhere(String method, String constraint, String why) {
      Methods methods = new Methods();

      assertThatIllegalArgumentException()
          .isThrownBy(() -> parameter(schemas, methods, method))
          .withMessageStartingWith("Cannot describe parameter 'value': @" + constraint + " " + why)
          .withMessageContaining("enforcedElsewhere()");
      assertThat(parameter(lenient, methods, method).isObject()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "past", "sizeOfAnything", "sizeOfABean", "minOfText", "maxOfText", "digitsOfText",
          "trueText", "patternOfANumber", "emailOfANumber", "blankList", "atMost", "either",
          "wildcard", "lower", "key", "argument", "deepArgument"
        })
    void nothing_is_written_for_one_enforced_elsewhere(String method) {
      Methods methods = new Methods();

      assertSchema(
          parameter(lenient, methods, method),
          parameter(MethodSchemas.create(mapper), methods, method).toString());
    }

    public record OnAField(@Past LocalDate date) {}

    public static class OnAGetter {
      private LocalDate date;

      @Past
      public LocalDate getDate() {
        return date;
      }

      public void setDate(LocalDate date) {
        this.date = date;
      }
    }

    @Checked
    public record OnAClass(String text) {}

    public static class Names extends ArrayList<@Size(max = 1) String> {
      @Serial private static final long serialVersionUID = 1L;
    }

    public static class Scores extends HashMap<String, @Positive Integer> {
      @Serial private static final long serialVersionUID = 1L;
    }

    public record InASupertype(Names names) {}

    public interface Shape extends Comparable<Box<@Size(max = 1) String>> {}

    public abstract static class InAnInterface implements Shape {}

    public record Range(int from, int to) {
      @JsonIgnore
      @AssertTrue
      public boolean isOrdered() {
        return from <= to;
      }
    }

    public static class HiddenGetter {
      private String text;

      @Size(max = 1)
      protected String getText() {
        return text;
      }
    }

    public static class InAGettersType {
      public List<@Size(max = 1) String> getNames() {
        return List.of();
      }
    }

    @ParameterizedTest
    @CsvSource({
      "OnAField, field 'date' of, Past",
      "OnAGetter, field 'date' of, Past",
      "OnAClass, OnAClass, Size",
      "Names, Names, Size",
      "Scores, Scores, Positive",
      "InASupertype, Names, Size",
      "InAnInterface, Shape, Size",
      "Range, Range, AssertTrue",
      "HiddenGetter, HiddenGetter, Size",
      "InAGettersType, InAGettersType, Size",
      "Gate, Gate, AssertTrue",
      "PastSetter, field 'date' of, Past",
      "NoField, NoField, Size",
      "NoFieldInside, NoFieldInside, Size"
    })
    void in_a_type_unless_enforced_elsewhere(String name, String where, String constraint)
        throws ClassNotFoundException {
      TypeRef<?> type = TypeRef.of(Class.forName(Refused.class.getName() + "$" + name));

      assertThatIllegalArgumentException()
          .isThrownBy(() -> schemas.schemaOf(type))
          .withMessageStartingWith("Cannot describe ")
          .withMessageContaining(where)
          .withMessageContaining("@" + constraint);
      assertThat(lenient.schemaOf(type).isObject()).isTrue();
    }

    public record Flagged(@Pattern(regexp = "a", flags = Pattern.Flag.COMMENTS) String text) {}

    @Test
    void a_regular_expression_without_an_equivalent_unless_enforced_elsewhere() {
      assertSchema(
          lenient.schemaOf(TypeRef.of(Flagged.class)),
          "{\"type\": \"object\", \"properties\": {\"text\": {\"type\": \"string\"}}}");
    }

    public record Door(@AssertTrue boolean isOpen) {}

    @Test
    void but_not_on_a_component_named_as_a_getter() {
      assertSchema(
          schemas.schemaOf(TypeRef.of(Door.class)).get("properties"),
          "{\"isOpen\": {\"type\": \"boolean\", \"const\": true}}");
    }

    public static class PastSetter {
      private LocalDate date;

      public LocalDate getDate() {
        return date;
      }

      public void setDate(@Past LocalDate date) {
        this.date = date;
      }
    }

    /** No field is named after what the mapper reads. */
    public static class NoField {
      private String stored;

      public void setText(@Size(max = 1) String text) {
        this.stored = text;
      }

      public String stored() {
        return stored;
      }
    }

    public static class NoFieldInside {
      private List<String> stored;

      public void setTexts(List<@Size(max = 1) String> texts) {
        this.stored = texts;
      }

      public List<String> stored() {
        return stored;
      }
    }

    /** The mapper reads {@code open}, which no field is named. */
    public static class Gate {
      private boolean isOpen;

      @AssertTrue
      public boolean isOpen() {
        return isOpen;
      }

      public void setOpen(boolean open) {
        this.isOpen = open;
      }
    }

    /** What the mapper leaves out is not described, and nor are methods that are no getters. */
    public static class Unaffected {
      @JsonIgnore @Past private LocalDate ignored;

      private String text;

      @Size(max = 1)
      public String getText() {
        return text;
      }

      public void setText(String text) {
        this.text = text;
      }

      @Size(max = 1)
      public String getOther(String of) {
        return of;
      }

      @Size(max = 1)
      public String gettysburg() {
        return "address";
      }

      @Size(max = 1)
      public static String getStatic() {
        return "";
      }
    }

    @Test
    void but_not_where_nothing_is_described() {
      assertSchema(
          schemas.schemaOf(TypeRef.of(Unaffected.class)),
          "{\"type\": \"object\", \"properties\": {\"text\": {\"type\": \"string\", \"maxLength\": 1}}}");
    }
  }

  @Nested
  class On_a_type_written_as_one_value {

    public record Code(@JsonValue @NotNull @Size(max = 3) String text) {}

    public static class Constructed {
      private final String text;

      public Constructed(@Size(max = 7) String text) {
        this.text = text;
      }

      Constructed(@Size(max = 1) String text, int times) {
        this.text = text.repeat(times);
      }

      @JsonValue
      public String text() {
        return text;
      }
    }

    public static class Made {
      private String text;

      @JsonCreator
      static Made of(@Size(max = 8) String text) {
        Made made = new Made();
        made.text = text;
        return made;
      }

      static Made other(@Size(max = 1) String text) {
        return of(text);
      }

      @JsonValue
      public String text() {
        return text;
      }
    }

    public static class Unnamed {
      @JsonValue
      @Size(max = 6)
      public String text() {
        return "";
      }
    }

    /** Its note is not in the text it is written as. */
    public record Labelled(@JsonValue String text, @Size(max = 3) String note) {}

    public static class Name {
      @Size(max = 4)
      private final String text = "";

      private final int length = 0;

      @JsonValue
      @Pattern(regexp = "[a-z]+")
      public String getText() {
        return text;
      }

      public int getLength() {
        return length;
      }
    }

    public static class Computed {
      @JsonValue
      @Size(max = 5)
      public String getText() {
        return "";
      }
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = {
          "Code | {\"type\": \"string\", \"maxLength\": 3}",
          "Name | {\"type\": \"string\", \"maxLength\": 4, \"pattern\": \"^[a-z]+$\"}",
          "Computed | {\"type\": \"string\", \"maxLength\": 5}",
          "Unnamed | {\"type\": \"string\", \"maxLength\": 6}",
          "Constructed | {\"type\": \"string\", \"maxLength\": 7}",
          "Made | {\"type\": \"string\", \"maxLength\": 8}"
        })
    void the_values_own_are_written(String name, String expected) throws ClassNotFoundException {
      Class<?> type = Class.forName(On_a_type_written_as_one_value.class.getName() + "$" + name);

      assertSchema(schemas.schemaOf(TypeRef.of(type)), expected);
    }

    public record Range(@NotNull Integer from, @Positive int to) {
      @JsonValue
      public String text() {
        return from + "-" + to;
      }
    }

    @ParameterizedTest
    @CsvSource({"Range, Positive", "Labelled, Size"})
    void any_other_is_refused(String name, String constraint) throws ClassNotFoundException {
      TypeRef<?> range =
          TypeRef.of(Class.forName(On_a_type_written_as_one_value.class.getName() + "$" + name));

      assertThatIllegalArgumentException()
          .isThrownBy(() -> schemas.schemaOf(range))
          .withMessageContaining(name + ": @" + constraint);
      assertSchema(lenient.schemaOf(range), "{\"type\": \"string\"}");
    }
  }

  @Nested
  class Null {

    @Test
    void is_refused_in_each_way_a_schema_admits_it() {
      assertRefused("{\"anyOf\": [{\"$ref\": \"#\"}, {\"type\": \"null\"}]}", "{\"$ref\": \"#\"}");
      assertRefused("{\"type\": [\"string\", \"null\"]}", "{\"type\": \"string\"}");
      assertRefused(
          "{\"type\": [\"string\", \"integer\", \"null\"]}",
          "{\"type\": [\"string\", \"integer\"]}");
      assertRefused("{}", "{\"not\": {\"type\": \"null\"}}");
      assertRefused("{\"type\": \"string\"}", "{\"type\": \"string\"}");
      assertRefused("{\"$ref\": \"#\"}", "{\"$ref\": \"#\"}");
    }

    private void assertRefused(String schema, String expected) {
      ObjectNode node = (ObjectNode) mapper.readTree(schema);

      SchemaNodes.refuseNull(node);

      assertSchema(node, expected);
    }
  }

  public record Items(List<@Size(max = 3) String> items) {}

  @Test
  void a_library_applies_what_it_has_inside_a_fields_type() {
    AnnotationLibrary titles =
        new AnnotationLibrary() {
          @Override
          public void register(SchemaGeneratorConfigBuilder config) {
            // It adds nothing to fields themselves.
          }

          @Override
          public void apply(AnnotatedElement element, ObjectNode schema, ObjectMapper mapper) {
            schema.put("title", "Item");
          }
        };
    MethodSchemas own = MethodSchemas.builder(mapper).annotations(titles).build();

    assertSchema(
        own.schemaOf(TypeRef.of(Items.class)).at("/properties/items"),
        "{\"type\": \"array\", \"items\": {\"type\": \"string\", \"title\": \"Item\"}}");
  }

  @Test
  void a_jdk_type_jackson_cannot_introspect_is_not_looked_at() {
    PropertyNames names = PropertyNames.read(mapper);

    assertThat(names.inputsWithoutField(Inflater.class)).isEmpty();
  }

  @Test
  void a_library_need_not_care_what_a_schema_leaves_out() {
    Annotation annotation = Refused.OnAClass.class.getAnnotation(Checked.class);

    new OpenApiAnnotations().undescribed(annotation);

    assertThat(annotation).isNotNull();
  }
}
