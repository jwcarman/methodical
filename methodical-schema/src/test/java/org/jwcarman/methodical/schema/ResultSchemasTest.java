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

import com.fasterxml.jackson.annotation.JsonBackReference;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonIncludeProperties;
import com.fasterxml.jackson.annotation.JsonManagedReference;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.victools.jsonschema.generator.MemberScope;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** A result is described as the mapper writes it, where a parameter is as the mapper reads it. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ResultSchemasTest {

  private static final ObjectMapper MAPPER = JsonMapper.builder().build();

  public static class Service {
    public Object call() {
      return null;
    }
  }

  private static ObjectNode result(MethodSchemas.Builder schemas, Class<?> type) {
    try {
      Method method = Service.class.getMethod("call");
      return schemas
          .returnType(_ -> TypeRef.of(type))
          .build()
          .returns(MethodInvoker.builder(method, new Service(), JsonNode.class).build())
          .orElseThrow();
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Set<String> properties(ObjectNode schema) {
    return new TreeSet<>(schema.path("properties").propertyNames());
  }

  private static Set<String> required(ObjectNode schema) {
    return new TreeSet<>(schema.path("required").valueStream().map(JsonNode::asString).toList());
  }

  public record Account(
      String id,
      @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String password,
      @JsonProperty(access = JsonProperty.Access.READ_ONLY) String created) {}

  @JsonIgnoreProperties(value = "both")
  public record Ignoring(String kept, String both) {}

  @JsonIgnoreProperties(value = "both", allowGetters = true)
  public record Getting(String kept, String both) {}

  @JsonIncludeProperties({"kept"})
  public record Including(String kept, String left) {}

  @JsonIgnoreProperties(value = "both", allowSetters = true)
  public record Setting(String kept, String both) {}

  public record Ignored(String kept, @JsonIgnore String secret) {}

  /** Ignored when read, and written. */
  public static class OneWay {
    private String text;

    @JsonProperty
    public String getText() {
      return text;
    }

    @JsonIgnore
    public void setText(String text) {
      this.text = text;
    }
  }

  public static class Parent {
    @JsonManagedReference public Child child;
  }

  public static class Child {
    public String name;
    @JsonBackReference public Parent parent;
    private String hidden;

    String hidden() {
      return hidden;
    }
  }

  public static class Bean {
    private String renamed;
    private String setOnly;
    private String hidden;
    @Nullable private String marked;

    @JsonProperty("written")
    public String getRenamed() {
      return renamed;
    }

    @JsonProperty("read")
    public void setRenamed(String renamed) {
      this.renamed = renamed;
    }

    public void setSetOnly(String setOnly) {
      this.setOnly = setOnly;
    }

    public String getMarked() {
      return marked;
    }

    String hidden() {
      return hidden + setOnly;
    }
  }

  static Stream<Arguments> written() {
    return Stream.of(
        Arguments.of(MAPPER, new Account("a", "secret", "now")),
        Arguments.of(MAPPER, new Ignoring("a", "b")),
        Arguments.of(MAPPER, new Getting("a", "b")),
        Arguments.of(MAPPER, new Setting("a", "b")),
        Arguments.of(MAPPER, new Including("a", "b")),
        Arguments.of(MAPPER, new Bean()),
        Arguments.of(
            JsonMapper.builder()
                .withConfigOverride(
                    Account.class,
                    o -> o.setIgnorals(JsonIgnoreProperties.Value.forIgnoredProperties("id")))
                .build(),
            new Account("a", "secret", "now")),
        Arguments.of(MAPPER, new Ignored("a", "b")),
        Arguments.of(MAPPER, new OneWay()),
        Arguments.of(MAPPER, new Child()),
        Arguments.of(MAPPER, new Parent()));
  }

  @ParameterizedTest
  @MethodSource("written")
  void the_properties_are_those_the_mapper_writes(ObjectMapper mapper, Object value) {
    assertThat(properties(result(MethodSchemas.builder(mapper), value.getClass())))
        .isNotEmpty()
        .isEqualTo(new TreeSet<>(mapper.valueToTree(value).propertyNames()));
  }

  @Test
  void the_same_type_as_a_parameter_is_as_the_mapper_reads_it() {
    MethodSchemas schemas = MethodSchemas.create(MAPPER);

    assertThat(properties(schemas.schemaOf(TypeRef.of(Account.class))))
        .containsExactly("id", "password");
    assertThat(properties(schemas.schemaOf(TypeRef.of(Bean.class)))).contains("read", "setOnly");
    assertThat(properties(schemas.schemaOf(TypeRef.of(Setting.class))))
        .containsExactly("both", "kept");
    assertThat(properties(schemas.schemaOf(TypeRef.of(Getting.class)))).containsExactly("kept");
    assertThat(properties(schemas.schemaOf(TypeRef.of(Child.class)))).containsExactly("name");
    assertThat(properties(schemas.schemaOf(TypeRef.of(Parent.class)))).containsExactly("child");
    assertThat(properties(schemas.schemaOf(TypeRef.of(Ignored.class)))).containsExactly("kept");
    assertThat(properties(schemas.schemaOf(TypeRef.of(OneWay.class)))).isEmpty();
  }

  /** Only an {@code Optional} or a {@code @Nullable} may be missing, or null. */
  public record Everything(
      String text,
      int number,
      Integer boxed,
      List<String> list,
      LocalDate date,
      @JsonInclude(JsonInclude.Include.ALWAYS) String always,
      @JsonInclude(JsonInclude.Include.NON_NULL) String nonNull,
      @JsonInclude(JsonInclude.Include.NON_DEFAULT) int nonDefault,
      Optional<String> optional,
      OptionalInt optionalInt,
      @Nullable String nullable) {

    static final Everything EMPTY =
        new Everything(
            null, 0, null, null, null, null, null, 0, Optional.empty(), OptionalInt.empty(), null);
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Sparse(
      String text, int number, @JsonInclude(JsonInclude.Include.ALWAYS) String always) {}

  @JsonInclude(JsonInclude.Include.USE_DEFAULTS)
  public record Defaults(String text, int number) {}

  private static JsonInclude.Value including(JsonInclude.Include include) {
    return JsonInclude.Value.construct(include, JsonInclude.Include.ALWAYS);
  }

  private static ObjectMapper mapperIncluding(JsonInclude.Include include) {
    return JsonMapper.builder().changeDefaultPropertyInclusion(_ -> including(include)).build();
  }

  private static ObjectMapper mapperIncluding(Class<?> type, JsonInclude.Include include) {
    return JsonMapper.builder()
        .withConfigOverride(type, o -> o.setInclude(including(include)))
        .build();
  }

  static final List<ObjectMapper> MAPPERS =
      List.of(
          MAPPER,
          mapperIncluding(JsonInclude.Include.NON_NULL),
          mapperIncluding(JsonInclude.Include.NON_ABSENT),
          mapperIncluding(JsonInclude.Include.NON_EMPTY),
          mapperIncluding(JsonInclude.Include.NON_DEFAULT),
          mapperIncluding(String.class, JsonInclude.Include.NON_NULL),
          mapperIncluding(Everything.class, JsonInclude.Include.NON_NULL),
          mapperIncluding(Sparse.class, JsonInclude.Include.ALWAYS),
          mapperIncluding(Sparse.class, JsonInclude.Include.NON_DEFAULT));

  @ParameterizedTest
  @FieldSource("MAPPERS")
  void a_property_is_required_when_even_an_empty_one_is_written(ObjectMapper mapper) {
    Set<String> optional = Set.of("optional", "optionalInt", "nullable");
    for (Object empty :
        List.of(Everything.EMPTY, new Sparse(null, 0, null), new Defaults(null, 0))) {
      Set<String> always = new TreeSet<>(mapper.valueToTree(empty).propertyNames());
      always.removeAll(optional);

      assertThat(
              required(result(MethodSchemas.builder(mapper).requireProperties(), empty.getClass())))
          .isEqualTo(always);
    }
  }

  @Test
  void nothing_is_required_of_a_result_by_default() {
    assertThat(required(result(MethodSchemas.builder(MAPPER), Everything.class))).isEmpty();
  }

  public static class MarkedGetter {
    private String text;

    @Nullable
    public String getText() {
      return text;
    }

    public void setText(String text) {
      this.text = text;
    }
  }

  /** Annotated on the declaration, and with a parameter that says nothing. */
  public static class MarkedSetterDeclaration {
    private String text;

    public String getText() {
      return text;
    }

    @jakarta.annotation.Nullable
    public void setText(String text) {
      this.text = text;
    }
  }

  public static class MarkedSetter {
    private String text;

    public String getText() {
      return text;
    }

    public void setText(@Nullable String text) {
      this.text = text;
    }
  }

  public static class Mixed {
    private String text;

    public String getText() {
      return text;
    }

    public void setText(String text) {
      this.text = text;
    }
  }

  /** Marked on the declaration: Jackson does not merge the annotations on a mixin's types. */
  public interface Mixin {
    @jakarta.annotation.Nullable
    String getText();
  }

  public static class MarkedCreator {
    private final String text;

    public MarkedCreator(@JsonProperty("text") @Nullable String text) {
      this.text = text;
    }

    public String getText() {
      return text;
    }
  }

  @ParameterizedTest
  @FieldSource("MARKED")
  void one_marked_nullable_admits_null_and_is_not_required(Class<?> type) {
    ObjectMapper mapper = JsonMapper.builder().addMixIn(Mixed.class, Mixin.class).build();
    MethodSchemas.Builder schemas = MethodSchemas.builder(mapper).requireProperties();

    for (ObjectNode schema :
        List.of(schemas.build().schemaOf(TypeRef.of(type)), result(schemas, type))) {
      assertThat(schema.at("/properties/text/type").valueStream().map(JsonNode::asString))
          .containsExactly("string", "null");
      assertThat(required(schema)).isEmpty();
    }
  }

  public record Primitive(@Nullable int number) {}

  @Test
  void a_primitive_is_never_null_whatever_it_is_marked() {
    MethodSchemas.Builder schemas = MethodSchemas.builder(MAPPER).requireProperties();

    for (ObjectNode schema :
        List.of(
            schemas.build().schemaOf(TypeRef.of(Primitive.class)),
            result(schemas, Primitive.class))) {
      assertThat(schema.at("/properties/number/type").asString()).isEqualTo("integer");
      assertThat(required(schema)).containsExactly("number");
    }
  }

  static final List<Class<?>> MARKED =
      List.of(
          MarkedGetter.class,
          MarkedSetter.class,
          MarkedSetterDeclaration.class,
          MarkedCreator.class,
          Mixed.class);

  public record Nested(Map<String, List<Account>> accounts) {}

  @Test
  void a_type_inside_the_result_is_as_written_too() {
    ObjectNode schema = result(MethodSchemas.builder(MAPPER).requireProperties(), Nested.class);

    assertThat(schema.findValues("password")).isEmpty();
    assertThat(schema.findValues("created")).isNotEmpty();
  }

  @Test
  void your_settings_and_libraries_reach_it() {
    ObjectNode schema =
        result(
            MethodSchemas.builder(MAPPER)
                .annotations(new OpenApiAnnotations())
                .configure(
                    config -> config.forFields().withDescriptionResolver(MemberScope::getName)),
            Sparse.class);

    assertThat(schema.at("/properties/text/description").asString()).isEqualTo("text");
  }
}
