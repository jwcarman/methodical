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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Parameter;
import java.lang.reflect.TypeVariable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** A library's one method works wherever its annotation is. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AnnotationLibraryTest {

  private static final String UNIT = "/properties/size/x-unit";

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
  private final JsonSchemas units =
      JsonSchemas.builder(mapper).annotations(AnnotationLibraryTest::unit).build();

  /** An annotation of one's own. */
  @Retention(RetentionPolicy.RUNTIME)
  public @interface Unit {
    String value();
  }

  private static void unit(AnnotatedElement element, ObjectNode schema) {
    Unit unit = element.getAnnotation(Unit.class);
    if (unit != null) {
      schema.put("x-unit", unit.value());
    }
  }

  public record Component(@Unit("cm") int size) {}

  public static class PublicField {
    @Unit("cm")
    public int size;
  }

  public static class OnGetter {
    private int size;

    @Unit("cm")
    public int getSize() {
      return size;
    }

    public void setSize(int size) {
      this.size = size;
    }
  }

  public static class OnSetter {
    private int size;

    public int getSize() {
      return size;
    }

    public void setSize(@Unit("cm") int size) {
      this.size = size;
    }
  }

  public static class OnCreator {
    @JsonCreator
    public OnCreator(@JsonProperty("size") @Unit("cm") int length) {
      // Only what it reads matters.
    }
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        Component.class,
        PublicField.class,
        OnGetter.class,
        OnSetter.class,
        OnCreator.class
      })
  void describes_a_property_by_whatever_declares_it(Class<?> type) {
    assertThat(units.forReading(type).at(UNIT).asString()).isEqualTo("cm");
  }

  @ParameterizedTest
  @ValueSource(classes = {Component.class, PublicField.class, OnGetter.class})
  void describes_a_property_that_is_written(Class<?> type) {
    assertThat(units.forWriting(type).at(UNIT).asString()).isEqualTo("cm");
  }

  /** Without a field of the property's name, unlike its builder. */
  @JsonDeserialize(builder = Built.Builder.class)
  public static class Built {
    private final int length;

    private Built(int length) {
      this.length = length;
    }

    public int length() {
      return length;
    }

    public static class Builder {
      private int size;

      public Builder withSize(@Unit("cm") int size) {
        this.size = size;
        return this;
      }

      public Built build() {
        return new Built(size);
      }
    }
  }

  @JsonDeserialize(builder = DescribedByField.Builder.class)
  public static class DescribedByField {
    @Schema(description = "Field")
    private final int size;

    private DescribedByField(int size) {
      this.size = size;
    }

    public int getSize() {
      return size;
    }

    public static class Builder {
      private int size;

      public Builder withSize(int size) {
        this.size = size;
        return this;
      }

      public DescribedByField build() {
        return new DescribedByField(size);
      }
    }
  }

  @Test
  void describes_a_property_by_the_parameter_of_its_builder() {
    assertThat(units.forReading(Built.class).at(UNIT).asString()).isEqualTo("cm");
  }

  @Test
  void is_given_the_parameter_of_a_builder_with_what_the_types_field_says() {
    assertThat(seen(DescribedByField.class, Parameter.class::isInstance))
        .singleElement()
        .extracting(schema -> schema.path("description").asString())
        .isEqualTo("Field");
  }

  public static class Tool {
    @Unit("cm")
    public int call(@Unit("cm") int size) {
      return size;
    }
  }

  @Test
  void describes_a_parameter_and_a_result() {
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                MethodSchemasTest.method(Tool.class, "call"), new Tool(), JsonNode.class)
            .resolver(json)
            .build();
    MethodSchemas schemas = MethodSchemas.create(units);

    assertThat(schemas.parameters(invoker, json).at(UNIT).asString()).isEqualTo("cm");
    assertThat(schemas.returns(invoker).orElseThrow().path("x-unit").asString()).isEqualTo("cm");
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        Component.class,
        PublicField.class,
        OnGetter.class,
        OnSetter.class,
        OnCreator.class
      })
  void requires_a_property_by_whatever_declares_it(Class<?> type) {
    AnnotationLibrary requiring =
        new AnnotationLibrary() {
          @Override
          public void describe(AnnotatedElement element, ObjectNode schema) {
            // Only what it requires matters here.
          }

          @Override
          public boolean requires(AnnotatedElement element) {
            return element.isAnnotationPresent(Unit.class);
          }
        };
    // One that needs no value for a primitive, so that only the library requires it.
    JsonSchemas schemas = JsonSchemas.builder(mapper).annotations(requiring).build();

    assertThat(schemas.forReading(type).path("required"))
        .extracting(JsonNode::asString)
        .containsExactly("size");
  }

  public static class Disagreeing {
    @Schema(description = "Field")
    private String field;

    private String getter;

    @JsonPropertyDescription("Field")
    private String jackson;

    @Schema(description = "Getter")
    public String getField() {
      return field;
    }

    public void setField(@Schema(description = "Setter") String field) {
      this.field = field;
    }

    @Schema(description = "Getter")
    public String getGetter() {
      return getter;
    }

    public void setGetter(@Schema(description = "Setter") String getter) {
      this.getter = getter;
    }

    public String getJackson() {
      return jackson;
    }

    public void setJackson(@Schema(description = "Setter") String jackson) {
      this.jackson = jackson;
    }
  }

  @Test
  void the_field_says_most_and_then_the_getter() {
    JsonNode properties =
        JsonSchemas.builder(mapper)
            .annotations(new OpenApiAnnotations())
            .build()
            .forReading(Disagreeing.class)
            .path("properties");

    assertThat(properties.at("/field/description").asString()).isEqualTo("Field");
    assertThat(properties.at("/getter/description").asString()).isEqualTo("Getter");
    assertThat(properties.at("/jackson/description").asString()).isEqualTo("Field");
  }

  public record Both(
      @Size(max = 4) @Schema(maxLength = 2) String shorter,
      @Size(max = 2) @Schema(maxLength = 4) String longer,
      @Min(1) @Max(9) @Schema(minimum = "7", maximum = "20") int bounds,
      @Pattern(regexp = "x") @Schema(pattern = "y") String pattern,
      @Email @Schema(format = "f") String email,
      @Digits(integer = 3, fraction = 2) @Schema(multipleOf = 0.5) BigDecimal steps,
      @Digits(integer = 3, fraction = 1) @Schema(multipleOf = 0.1) BigDecimal same,
      @Digits(integer = 3, fraction = 0) @Schema(multipleOf = 1) BigDecimal whole) {}

  public static class BothTool {
    public void call(
        @Size(max = 4) @Schema(maxLength = 2) String shorter,
        @Size(max = 2) @Schema(maxLength = 4) String longer,
        @Min(1) @Max(9) @Schema(minimum = "7", maximum = "20") int bounds,
        @Pattern(regexp = "x") @Schema(pattern = "y") String pattern,
        @Email @Schema(format = "f") String email,
        @Digits(integer = 3, fraction = 2) @Schema(multipleOf = 0.5) BigDecimal steps,
        @Digits(integer = 3, fraction = 1) @Schema(multipleOf = 0.1) BigDecimal same,
        @Digits(integer = 3, fraction = 0) @Schema(multipleOf = 1) BigDecimal whole) {
      // Only its parameters matter.
    }
  }

  private void assertLimits(JsonNode properties) {
    assertThat(properties.at("/shorter/maxLength").asInt()).isEqualTo(2);
    assertThat(properties.at("/longer/maxLength").asInt()).isEqualTo(2);
    assertThat(properties.at("/bounds/minimum").asInt()).isEqualTo(7);
    assertThat(properties.at("/bounds/maximum").asInt()).isEqualTo(9);
    assertThat(properties.path("pattern").findValuesAsString("pattern"))
        .containsExactlyInAnyOrder("^x$", "y");
    assertThat(properties.at("/email/format").asString()).isEqualTo("email");
    assertThat(properties.path("steps").findValuesAsString("multipleOf"))
        .containsExactlyInAnyOrder("0.01", "0.5");
    assertThat(properties.path("same").findValuesAsString("multipleOf")).containsExactly("0.1");
    assertThat(properties.path("whole").findValues("multipleOf")).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void every_limit_holds_whichever_library_is_first(boolean jakartaFirst) {
    AnnotationLibrary jakarta = new JakartaValidationAnnotations();
    AnnotationLibrary openApi = new OpenApiAnnotations();
    JsonSchemas schemas =
        JsonSchemas.builder(mapper)
            .annotations(jakartaFirst ? jakarta : openApi)
            .annotations(jakartaFirst ? openApi : jakarta)
            .build();
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                MethodSchemasTest.method(BothTool.class, "call"), new BothTool(), JsonNode.class)
            .resolver(json)
            .build();

    assertLimits(schemas.forReading(Both.class).path("properties"));
    assertLimits(MethodSchemas.create(schemas).parameters(invoker, json).path("properties"));
  }

  public record Example(@Schema(example = "7") int number, @Schema(example = "a") String text) {}

  @Test
  void openapi_gives_a_field_its_example() {
    JsonNode properties =
        JsonSchemas.builder(mapper)
            .annotations(new OpenApiAnnotations())
            .build()
            .forWriting(Example.class)
            .path("properties");

    assertThat(properties.at("/number/examples/0").isInt()).isTrue();
    assertThat(properties.at("/text/examples/0").asString()).isEqualTo("a");
  }

  public record Dated(@JsonFormat(pattern = "dd/MM/yyyy") LocalDate day) {}

  @Test
  void a_format_of_your_own_stays_where_the_mapper_has_a_pattern() {
    JsonSchemas schemas =
        JsonSchemas.builder(mapper)
            .configure(config ->
                config
                    .forFields()
                    .withInstanceAttributeOverride((node, _, _) -> node.put("format", "day-first")))
            .build();

    assertThat(schemas.forReading(Dated.class).findValuesAsString("format"))
        .containsExactly("day-first");
  }

  public record Doors(@AssertTrue boolean isOpen, boolean open) {}

  @Test
  void a_records_accessor_declares_the_component_of_its_name() {
    JsonNode properties =
        JsonSchemas.builder(mapper)
            .annotations(new JakartaValidationAnnotations())
            .build()
            .forReading(Doors.class)
            .path("properties");

    assertThat(properties.at("/isOpen/const").asBoolean()).isTrue();
    assertThat(properties.path("open").has("const")).isFalse();
  }

  public enum Sky {
    CLEAR,
    CLOUDY
  }

  @Schema(description = "A place")
  public record Place(String name) {}

  public static class Home {
    public void setHome(Place home) {
      // Only its parameter matters.
    }
  }

  public static class Homes {
    public void setHome(Place home) {
      // Only its parameter matters.
    }

    public void setWork(Place work) {
      // Only its parameter matters.
    }
  }

  /** What is written for one use has its type's description, and what is shared refers to it. */
  @Test
  void sees_the_description_of_a_type_only_where_it_is_written_in_place() {
    assertThat(seenOfPlaces(Home.class))
        .singleElement()
        .satisfies(schema -> {
          assertThat(schema.path("description").asString()).isEqualTo("A place");
          assertThat(schema.has("$ref")).isFalse();
        });
    assertThat(seenOfPlaces(Homes.class))
        .hasSize(2)
        .allSatisfy(schema -> {
          assertThat(schema.has("description")).isFalse();
          assertThat(schema.path("$ref").asString()).isEqualTo("#/$defs/Place");
        });
  }

  private List<ObjectNode> seenOfPlaces(Class<?> type) {
    return seen(type, element -> element instanceof Parameter of && of.getType() == Place.class);
  }

  /** The schema a library registered after {@code @Schema}'s is given with each {@code element}. */
  private List<ObjectNode> seen(Class<?> type, Predicate<AnnotatedElement> element) {
    List<ObjectNode> seen = new ArrayList<>();
    JsonSchemas.builder(mapper)
        .annotations(new OpenApiAnnotations())
        .annotations((each, schema) -> {
          if (element.test(each)) {
            seen.add(schema.deepCopy());
          }
        })
        .build()
        .forReading(type);
    return seen;
  }

  public record Nullables(
      @Schema(description = "raw", title = "raw", example = "CLEAR") @Nullable Sky sky,
      @Schema(description = "raw") Optional<Place> place,
      @Nullable Place bare) {}

  @Test
  void a_text_of_a_nullable_value_is_in_one_place() {
    AnnotationLibrary resolving =
        (_, schema) -> {
          for (String keyword : List.of("title", "description")) {
            if (schema.path(keyword).asString("").equals("raw")) {
              schema.put(keyword, "resolved");
            }
          }
        };
    JsonNode properties =
        JsonSchemas.builder(mapper)
            .annotations(new OpenApiAnnotations())
            .annotations(resolving)
            .build()
            .forReading(Nullables.class)
            .path("properties");

    assertThat(properties.path("sky").findValuesAsString("description"))
        .containsExactly("resolved");
    assertThat(properties.path("sky").findValuesAsString("title")).containsExactly("resolved");
    assertThat(properties.at("/sky/description").asString()).isEqualTo("resolved");
    assertThat(properties.path("sky").findValues("examples")).hasSize(1);
    assertThat(properties.at("/place/description").asString()).isEqualTo("resolved");
    assertThat(properties.at("/bare/description").isMissingNode()).isTrue();
  }

  public record Leaf(@Size(max = 4) String name) {}

  public record Twig(@Size(max = 4) String name, Leaf leaf) {}

  /** Its schema is shared, and copied for a use that says more of it, with what is inside. */
  public interface Trees extends Map<String, Tree> {}

  public record Tree(
      @Size(max = 2) Trees first, @Size(max = 3) Trees second, Optional<Twig> twig) {}

  public static class Forest {
    public void setTrees(@Size(max = 3) Trees trees) {
      // Only its parameter matters.
    }

    public void setMore(Optional<Trees> trees) {
      // Only its parameter matters.
    }

    public void setTwig(Twig twig) {
      // Only its parameter matters.
    }
  }

  public interface Leaves extends Map<String, Leaf> {}

  public static class Bag {
    public void setFew(@Size(max = 2) Leaves leaves) {
      // Only its parameter matters.
    }

    public void setSome(@Size(max = 3) Leaves leaves) {
      // Only its parameter matters.
    }
  }

  /** The schema of a bag is described before that of the leaves it has a copy of. */
  public record Bags(Bag one, Bag two) {}

  @ParameterizedTest
  @ValueSource(classes = {Twig.class, Tree.class, Forest.class, Bags.class})
  void is_given_schemas_that_can_be_printed(Class<?> type) {
    List<String> printed = new ArrayList<>();
    JsonSchemas schemas =
        JsonSchemas.builder(mapper)
            .annotations((_, schema) -> printed.add(schema.toString()))
            .annotations(new JakartaValidationAnnotations())
            .build();

    JsonNode schema = schemas.forReading(type);

    assertThat(printed).isNotEmpty().noneMatch(text -> text.contains("methodical"));
    assertThat(schema.findValues("maxLength")).isNotEmpty();
  }

  @Test
  void is_not_asked_about_a_class_that_is_described() {
    List<AnnotatedType> types = new ArrayList<>();
    JsonSchemas schemas =
        JsonSchemas.builder(mapper)
            .annotations((element, _) -> {
              if (element instanceof AnnotatedType type) {
                types.add(type);
              }
            })
            .build();

    schemas.forReading(Component.class);

    assertThat(types).noneMatch(type -> type.getType() instanceof TypeVariable);
  }
}
