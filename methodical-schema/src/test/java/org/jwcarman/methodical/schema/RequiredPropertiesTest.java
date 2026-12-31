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

import com.fasterxml.jackson.annotation.JacksonInject;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import java.lang.reflect.AnnotatedElement;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.specular.TypeRef;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.InjectableValues;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Which properties of the types described are {@code required}. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RequiredPropertiesTest {

  private static List<String> required(JsonSchemas schemas, Class<?> type) {
    return schemas
        .forReading(TypeRef.of(type))
        .path("required")
        .valueStream()
        .map(JsonNode::asString)
        .toList();
  }

  public record Order(
      int count,
      String sku,
      Optional<String> note,
      OptionalInt priority,
      @Nullable String gift,
      @JsonProperty(required = true) String buyer,
      @JsonSetter(nulls = Nulls.FAIL) String seller) {}

  /** Every property of an {@link Order}. */
  private static final String ORDER =
      """
      {"count": 1, "sku": "s", "note": "n", "priority": 1, "gift": "g", "buyer": "b",
       "seller": "s"}
      """;

  public static class Bean {
    public int count = 5;
    public String name;
    public Optional<String> note = Optional.empty();
    @Nullable public String gift;

    @JsonProperty(required = true)
    public String ignoredByTheMapper;

    private String readOnly;

    public String getReadOnly() {
      return readOnly;
    }
  }

  @Nested
  class By_default {

    static Stream<Arguments> mappers() {
      return Stream.of(
          Arguments.of("default", JsonMapper.builder().build()),
          Arguments.of(
              "null primitives allowed",
              JsonMapper.builder()
                  .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                  .build()),
          Arguments.of(
              "missing creator properties refused",
              JsonMapper.builder()
                  .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                  .build()),
          Arguments.of(
              "null creator properties refused",
              JsonMapper.builder()
                  .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                  .build()),
          Arguments.of("nulls refused", nulls(Nulls.FAIL)),
          Arguments.of("nulls read as empty", nulls(Nulls.AS_EMPTY)));
    }

    private static ObjectMapper nulls(Nulls nulls) {
      return JsonMapper.builder()
          .changeDefaultNullHandling(handling -> JsonSetter.Value.forValueNulls(nulls))
          .build();
    }

    /** Holds on every version of Jackson, though which properties they are differs. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("mappers")
    void a_property_is_required_when_the_mapper_refuses_an_object_without_it(
        String description, ObjectMapper mapper) {
      ObjectNode order = (ObjectNode) mapper.readTree(ORDER);
      List<String> refused =
          order.propertyNames().stream()
              .filter(name -> refuses(mapper, order.deepCopy().without(name)))
              .toList();

      assertThat(required(JsonSchemas.create(mapper), Order.class))
          .as(description)
          .containsExactlyInAnyOrderElementsOf(refused)
          .contains("buyer", "seller");
    }

    private static boolean refuses(ObjectMapper mapper, JsonNode json) {
      try {
        mapper.treeToValue(json, Order.class);
        return false;
      } catch (JacksonException _) {
        return true;
      }
    }

    @Test
    void a_beans_properties_are_not_required() {
      assertThat(required(JsonSchemas.create(JsonMapper.builder().build()), Bean.class)).isEmpty();
    }

    /** The only kind of creator a mapper that sees no others reads. */
    public static class Annotated {
      private final int count;

      @JsonCreator
      Annotated(@JsonProperty("count") int count) {
        this.count = count;
      }

      @JsonProperty("count")
      int count() {
        return count;
      }
    }

    @Test
    void a_mapper_that_sees_only_what_is_annotated_is_asked_too() {
      ObjectMapper mapper =
          JsonMapper.builder()
              .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
              .changeDefaultVisibility(visibility ->
                  visibility.withVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE))
              .build();

      assertThat(required(JsonSchemas.create(mapper), Annotated.class)).isEmpty();
    }
  }

  @Nested
  class With_require_properties {

    private final ObjectMapper mapper =
        JsonMapper.builder()
            .injectableValues(new InjectableValues.Std().addValue("tenant", "acme"))
            .build();
    private final JsonSchemas schemas = JsonSchemas.builder(mapper).requireProperties().build();

    public record Injected(@JacksonInject("tenant") String tenant, String name) {}

    public record Nesting(List<Inner> inners) {}

    public record Inner(String text) {}

    /** Its creator parameter says what its field doesn't. */
    public static class Created {
      private final String text;
      private final String plain;

      @JsonCreator
      public Created(
          @JsonProperty("text") @Nullable String text, @JsonProperty("plain") String plain) {
        this.text = text;
        this.plain = plain;
      }

      public String getText() {
        return text;
      }

      public String getPlain() {
        return plain;
      }
    }

    @Test
    void every_property_is_required_unless_optional_or_nullable() {
      assertThat(required(schemas, Order.class))
          .containsExactlyInAnyOrder("count", "sku", "buyer", "seller");
    }

    @Test
    void a_beans_properties_are_too_but_not_one_the_mapper_does_not_read() {
      assertThat(required(schemas, Bean.class))
          .containsExactlyInAnyOrder("count", "name", "ignoredByTheMapper");
    }

    @Test
    void properties_at_any_depth_are_required() {
      JsonNode schema = schemas.forReading(Nesting.class);

      assertThat(schema.at("/properties/inners/items/required"))
          .extracting(JsonNode::asString)
          .containsExactly("text");
    }

    @Test
    void nullable_counts_on_a_creator_parameter() {
      assertThat(required(schemas, Created.class)).containsExactly("plain");
      assertThat(schemas.forReading(Created.class).at("/properties/text/type"))
          .extracting(JsonNode::asString)
          .containsExactly("string", "null");
    }

    @Test
    void a_value_the_application_injects_is_not_asked_of_the_caller() {
      assertThat(required(schemas, Injected.class)).containsExactly("name");
    }

    @Test
    void nor_by_a_mapper_that_refuses_missing_creator_properties() {
      ObjectMapper strict =
          JsonMapper.builder()
              .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
              .injectableValues(new InjectableValues.Std().addValue("tenant", "acme"))
              .build();

      assertThat(strict.readValue("{\"name\": \"n\"}", Injected.class))
          .isEqualTo(new Injected("acme", "n"));
      assertThat(required(JsonSchemas.create(strict), Injected.class)).containsExactly("name");
    }

    @Test
    void a_required_check_of_your_own_adds_to_it() {
      JsonSchemas own =
          JsonSchemas.builder(mapper)
              .requireProperties()
              .configure(config ->
                  config
                      .forFields()
                      .withRequiredCheck(field -> field.getDeclaredName().equals("note")))
              .build();

      assertThat(required(own, Order.class))
          .containsExactlyInAnyOrder("count", "sku", "buyer", "seller", "note");
    }
  }

  public record Noted(String note) {}

  public static class Note {
    public String note;
  }

  /** Refuses null everywhere, but requires nothing. */
  private static final class NeverNull implements AnnotationLibrary {
    @Override
    public void register(SchemaGeneratorConfigBuilder config) {
      // Nothing for the generator to know.
    }

    @Override
    public void apply(AnnotatedElement element, ObjectNode schema, ObjectMapper mapper) {
      // Only what it says about null matters here.
    }

    @Override
    public boolean refusesNull(AnnotatedElement element) {
      return true;
    }
  }

  @ParameterizedTest
  @ValueSource(classes = {Noted.class, Note.class})
  void refusing_null_alone_does_not_require_a_property(Class<?> type) {
    JsonSchemas neverNull =
        JsonSchemas.builder(JsonMapper.builder().build()).annotations(new NeverNull()).build();

    assertThat(neverNull.forReading(type).has("required")).isFalse();
  }
}
