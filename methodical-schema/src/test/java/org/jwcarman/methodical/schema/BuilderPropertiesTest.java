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
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.annotation.JsonValue;
import com.github.victools.jsonschema.generator.Option;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonPOJOBuilder;
import tools.jackson.databind.json.JsonMapper;

/** Types the mapper reads with a builder ({@code @JsonDeserialize(builder = ...)}). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BuilderPropertiesTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final JsonSchemas schemas = JsonSchemas.create(mapper);
  private final JsonSchemas constrained =
      JsonSchemas.builder(mapper)
          .annotations(new JakartaValidationAnnotations())
          .annotations(new OpenApiAnnotations())
          .build();

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  @JsonDeserialize(builder = Person.Builder.class)
  public static class Person {
    @NotNull
    @Size(max = 9)
    private final String name;

    private final int age;

    private Person(Builder builder) {
      this.name = builder.name;
      this.age = builder.age;
    }

    public String getName() {
      return name;
    }

    public int getAge() {
      return age;
    }

    public boolean isAdult() {
      return age > 17;
    }

    public static class Builder {
      private String name;
      private int age;

      public Builder withName(String name) {
        this.name = name;
        return this;
      }

      public Builder withAge(@Max(150) int age) {
        this.age = age;
        return this;
      }

      public Person build() {
        return new Person(this);
      }
    }
  }

  @Test
  void are_those_the_builder_takes() {
    assertThat(mapper.readValue("{\"name\": \"Al\", \"age\": 3}", Person.class).getName())
        .isEqualTo("Al");
    assertSchema(
        schemas.forReading(Person.class),
        """
        {"type": "object",
         "properties": {"name": {"type": "string"}, "age": {"type": "integer"}}}
        """);
    assertSchema(
        JsonSchemas.builder(mapper).requireProperties().build().forReading(Person.class),
        """
        {"type": "object",
         "properties": {"name": {"type": "string"}, "age": {"type": "integer"}},
         "required": ["age", "name"]}
        """);
  }

  @Test
  void are_constrained_by_the_type_and_by_the_builder() {
    assertSchema(
        constrained.forReading(Person.class),
        """
        {"type": "object",
         "properties": {
           "name": {"type": "string", "maxLength": 9},
           "age": {"type": "integer", "maximum": 150}},
         "required": ["name"]}
        """);
  }

  @Test
  void are_the_types_own_when_written() {
    assertSchema(
        schemas.forWriting(Person.class),
        """
        {"type": "object",
         "properties": {
           "name": {"type": "string"},
           "age": {"type": "integer"},
           "adult": {"type": "boolean"}}}
        """);
  }

  @JsonDeserialize(builder = Renamed.Builder.class)
  public static class Renamed {
    private final String fullName;
    private final String nick;

    private Renamed(Builder builder) {
      this.fullName = builder.fullName;
      this.nick = builder.nick;
    }

    public String text() {
      return fullName + nick;
    }

    @JsonPOJOBuilder(withPrefix = "", buildMethodName = "make")
    @JsonIgnoreProperties("secret")
    public static class Builder {
      private String fullName;
      private String nick;

      @JsonProperty("full_name")
      public Builder fullName(String fullName) {
        this.fullName = fullName;
        return this;
      }

      public Builder nick(@Nullable String nick) {
        this.nick = nick;
        return this;
      }

      public Builder secret(String secret) {
        throw new IllegalStateException(secret);
      }

      public Renamed make() {
        return new Renamed(this);
      }
    }
  }

  @Test
  void have_the_names_the_builder_gives_them() {
    String json = "{\"full_name\": \"a\", \"nick\": \"b\"}";
    assertThat(mapper.readValue(json, Renamed.class).text()).isEqualTo("ab");
    assertSchema(
        schemas.forReading(Renamed.class),
        """
        {"type": "object",
         "properties": {
           "full_name": {"type": "string"},
           "nick": {"type": ["string", "null"]}}}
        """);
  }

  @JsonDeserialize(builder = TitledBuilder.class)
  public interface Titled {
    @NotNull
    @Schema(description = "What it is called")
    String getTitle();

    @Schema(description = "What it says about itself")
    default String getAbout() {
      return getTitle();
    }
  }

  public static class TitledBuilder {
    private String given;

    public TitledBuilder withTitle(String title) {
      this.given = title;
      return this;
    }

    public Titled build() {
      return () -> given;
    }
  }

  @Test
  void are_described_by_the_getter_when_the_type_has_no_field() {
    assertThat(mapper.readValue("{\"title\": \"a\"}", Titled.class).getTitle()).isEqualTo("a");
    assertSchema(
        constrained.forReading(Titled.class),
        """
        {"type": "object",
         "properties": {"title": {"type": "string", "description": "What it is called"}},
         "required": ["title"]}
        """);
  }

  @JsonDeserialize(builder = ByField.Builder.class)
  public record ByField(String day, Object other) {

    public static class Builder {
      @JsonProperty private LocalDate day;
      @NotNull public Integer count;

      public ByField build() {
        return new ByField(day.toString(), count);
      }
    }
  }

  @Test
  void can_be_fields_of_the_builder() {
    String json = "{\"day\": \"2026-01-02\", \"count\": 3}";
    assertThat(mapper.readValue(json, ByField.class)).isEqualTo(new ByField("2026-01-02", 3));
    assertSchema(
        constrained.forReading(ByField.class),
        """
        {"type": "object",
         "properties": {
           "day": {"type": "string", "format": "date"},
           "count": {"type": "integer"}},
         "required": ["count"]}
        """);
  }

  @JsonDeserialize(builder = Labelled.Builder.class)
  public record Labelled(@Size(min = 1) String label, String text) {

    public static class Builder {
      @NotNull
      @Size(max = 3)
      private String label;

      private String kept;

      public Builder withLabel(String label) {
        this.label = label;
        return this;
      }

      @NotNull
      @Size(max = 4)
      public String getText() {
        return kept;
      }

      public Builder withText(String text) {
        this.kept = text;
        return this;
      }

      public Labelled build() {
        return new Labelled(label, kept);
      }
    }
  }

  @JsonDeserialize(builder = Hidden.Builder.class)
  public static class Hidden {
    private final String seen;

    private Hidden(String seen) {
      this.seen = seen;
    }

    public String shown() {
      return seen;
    }

    public static class Builder {
      @NotNull
      @Size(max = 3)
      @Schema(description = "The label")
      private String label;

      public Builder withLabel(@Size(min = 1) String label) {
        this.label = label;
        return this;
      }

      public Hidden build() {
        return new Hidden(label);
      }
    }
  }

  @JsonDeserialize(builder = Dated.Builder.class)
  public record Dated(LocalDate day) {

    public static class Builder {
      @Past private LocalDate day;

      public Builder withDay(LocalDate day) {
        this.day = day;
        return this;
      }

      public Dated build() {
        return new Dated(day);
      }
    }
  }

  @Test
  void are_constrained_by_the_builders_fields_and_getters_when_a_method_sets_them() {
    assertThat(mapper.readValue("{\"label\": \"a\", \"text\": \"b\"}", Labelled.class))
        .isEqualTo(new Labelled("a", "b"));
    assertSchema(
        constrained.forReading(Labelled.class),
        """
        {"type": "object",
         "properties": {
           "label": {"type": "string", "minLength": 1, "maxLength": 3},
           "text": {"type": "string", "maxLength": 4}},
         "required": ["label", "text"]}
        """);
  }

  @Test
  void are_described_by_the_builders_field_when_the_type_has_none() {
    assertThat(mapper.readValue("{\"label\": \"a\"}", Hidden.class).shown()).isEqualTo("a");
    assertSchema(
        constrained.forReading(Hidden.class),
        """
        {"type": "object",
         "properties": {
           "label": {
             "type": "string", "minLength": 1, "maxLength": 3, "description": "The label"}},
         "required": ["label"]}
        """);
  }

  @Test
  void with_a_constraint_on_the_builders_field_a_schema_cannot_enforce_are_refused() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> constrained.forReading(Dated.class))
        .withMessageContaining("@Past");
  }

  @JsonDeserialize(builder = ByCreator.Builder.class)
  public record ByCreator(int id) {

    public static class Builder {
      private final int id;

      @JsonCreator
      Builder(@JsonProperty(value = "id", required = true) int id) {
        this.id = id;
      }

      public ByCreator build() {
        return new ByCreator(id);
      }
    }
  }

  @Test
  void are_required_when_the_builder_cannot_be_made_without_them() {
    assertThat(mapper.readValue("{\"id\": 3}", ByCreator.class)).isEqualTo(new ByCreator(3));
    assertSchema(
        schemas.forReading(ByCreator.class),
        """
        {"type": "object", "properties": {"id": {"type": "integer"}}, "required": ["id"]}
        """);
  }

  public abstract static class ItemsBuilder<E> {
    protected List<E> given;

    public ItemsBuilder<E> withItems(List<E> items) {
      this.given = items;
      return this;
    }
  }

  @JsonDeserialize(builder = Page.Builder.class)
  public record Page<T>(List<T> items) {

    public static class Builder<T> extends ItemsBuilder<T> {
      public Page<T> build() {
        return new Page<>(given);
      }
    }
  }

  @JsonDeserialize(builder = Listing.Builder.class)
  public static class Listing<T> {
    private final List<T> listed;

    private Listing(List<T> listed) {
      this.listed = listed;
    }

    public List<T> all() {
      return listed;
    }

    public static class Builder<T> extends ItemsBuilder<T> {
      public Listing<T> build() {
        return new Listing<>(given);
      }
    }
  }

  @Test
  void have_the_type_arguments_of_the_type() {
    String dates =
        """
        {"type": "object",
         "properties": {
           "items": {"type": "array", "items": {"type": "string", "format": "date"}}}}
        """;

    assertSchema(schemas.forReading(new TypeRef<Page<LocalDate>>() {}), dates);
    assertSchema(schemas.forReading(new TypeRef<Listing<LocalDate>>() {}), dates);
  }

  @JsonDeserialize(builder = Pair.Builder.class)
  public record Pair<A, Z>(A a, Z z) {

    public static class Builder<Z, A> {
      private A first;
      private Z second;

      public Builder<Z, A> withA(A a) {
        this.first = a;
        return this;
      }

      public Builder<Z, A> withZ(Z z) {
        this.second = z;
        return this;
      }

      public Pair<A, Z> build() {
        return new Pair<>(first, second);
      }
    }
  }

  @JsonDeserialize(builder = Other.Builder.class)
  public record Other<T>(List<T> items) {

    public static class Builder<X> extends ItemsBuilder<X> {
      public Other<X> build() {
        return new Other<>(given);
      }
    }
  }

  @JsonDeserialize(builder = Chained.Builder.class)
  public static class Chained<T> {
    private final Object seen;

    private Chained(Object seen) {
      this.seen = seen;
    }

    public Object shown() {
      return seen;
    }

    public static class Builder<T, B extends Builder<T, B>> {
      private List<T> kept;

      public Builder<T, B> withValues(List<@Size(max = 10) T> values) {
        this.kept = values;
        return this;
      }

      public Chained<T> build() {
        return new Chained<>(kept);
      }
    }
  }

  public static class Holding<T> {
    protected T held;

    public void setHeld(T held) {
      this.held = held;
    }
  }

  @JsonDeserialize(builder = Shared.Builder.class)
  public static class Shared extends Holding<LocalDate> {

    @JsonPOJOBuilder(withPrefix = "set")
    public static class Builder extends Holding<Integer> {
      public Shared build() {
        Shared shared = new Shared();
        shared.setHeld(LocalDate.ofEpochDay(held));
        return shared;
      }
    }
  }

  @Test
  void have_the_type_arguments_of_the_type_by_name() {
    TypeRef<Pair<Integer, LocalDate>> pair = new TypeRef<>() {};
    assertThat(read("{\"a\": 1, \"z\": \"2026-01-02\"}", pair))
        .isEqualTo(new Pair<>(1, LocalDate.of(2026, 1, 2)));
    assertSchema(
        schemas.forReading(pair),
        """
        {"type": "object",
         "properties": {"a": {"type": "integer"}, "z": {"type": "string", "format": "date"}}}
        """);
  }

  @Test
  void have_any_type_for_a_type_parameter_the_type_has_not() {
    TypeRef<Other<LocalDate>> other = new TypeRef<>() {};
    assertThat(read("{\"items\": [\"zz\"]}", other)).hasToString("Other[items=[zz]]");
    assertSchema(
        schemas.forReading(other),
        """
        {"type": "object", "properties": {"items": {"type": "array", "items": {}}}}
        """);
  }

  @Test
  void have_the_type_arguments_when_the_builder_has_more_type_parameters() {
    TypeRef<Chained<LocalDate>> dates = new TypeRef<>() {};
    assertThat(read("{\"values\": [\"2026-01-02\"]}", dates).shown())
        .isEqualTo(List.of(LocalDate.of(2026, 1, 2)));
    assertSchema(
        schemas.forReading(dates),
        """
        {"type": "object",
         "properties": {
           "values": {"type": "array", "items": {"type": "string", "format": "date"}}}}
        """);
    assertSchema(
        constrained.forReading(new TypeRef<Chained<String>>() {}),
        """
        {"type": "object",
         "properties": {
           "values": {"type": "array", "items": {"type": "string", "maxLength": 10}}}}
        """);
  }

  @Test
  void have_the_builders_type_when_both_extend_a_generic_one() {
    assertThat(mapper.readValue("{\"held\": 3}", Shared.class).held)
        .isEqualTo(LocalDate.of(1970, 1, 4));
    assertSchema(
        schemas.forReading(Shared.class),
        """
        {"type": "object", "properties": {"held": {"type": "integer"}}}
        """);
  }

  private <T> T read(String json, TypeRef<T> type) {
    return mapper.readValue(json, mapper.getTypeFactory().constructType(type.type()));
  }

  /** What a builder below makes, so that a test can see what it was given. */
  public static class Made {
    private final Object made;

    private Made(Object made) {
      this.made = made;
    }

    public Object shown() {
      return made;
    }
  }

  public static class Keeping {
    protected String kept;

    @Size(max = 2)
    public String getName() {
      return kept;
    }
  }

  @JsonDeserialize(builder = Getters.Builder.class)
  public static class Getters extends Made {
    private Getters(Object made) {
      super(made);
    }

    public static class Builder extends Keeping {
      private String text;
      private String code;

      @Override
      public String getName() {
        return kept;
      }

      public Builder withName(String name) {
        this.kept = name;
        return this;
      }

      @JsonIgnore
      @Size(max = 4)
      public String getText() {
        return text;
      }

      @JsonProperty
      public Builder withText(String text) {
        this.text = text;
        return this;
      }

      @Size(max = 5)
      String getCode() {
        return code;
      }

      public Builder withCode(String code) {
        this.code = code;
        return this;
      }

      public Getters build() {
        return new Getters(kept + text + code);
      }
    }
  }

  @Test
  void are_constrained_by_every_getter_of_the_builder() {
    assertThat(
            mapper
                .readValue("{\"name\": \"a\", \"text\": \"b\", \"code\": \"c\"}", Getters.class)
                .shown())
        .isEqualTo("abc");
    assertSchema(
        constrained.forReading(Getters.class),
        """
        {"type": "object",
         "properties": {
           "name": {"type": "string", "maxLength": 2},
           "text": {"type": "string", "maxLength": 4},
           "code": {"type": "string", "maxLength": 5}}}
        """);
  }

  @JsonDeserialize(builder = Unread.Builder.class)
  public static class Unread {

    public static class Builder {
      @Size(max = 4)
      public String getCode() {
        return "";
      }

      public Unread build() {
        return new Unread();
      }
    }
  }

  @Constraint(validatedBy = {})
  @Retention(RetentionPolicy.RUNTIME)
  public @interface Consistent {
    String message() default "";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
  }

  @JsonDeserialize(builder = Whole.Builder.class)
  public static class Whole {

    @Consistent
    public static class Builder {
      public Whole build() {
        return new Whole();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        Unread.class,
        Whole.class,
        Wrapped.class,
        Issued.class,
        Spoken.class,
        KeyHolder.class,
        ValueHolder.class
      })
  void with_a_constraint_of_the_builder_or_type_no_property_has_are_refused(Class<?> type) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> constrained.forReading(type))
        .withMessageContaining("Cannot describe");
  }

  public record Address(String city) {}

  @JsonDeserialize(builder = Wrapped.Builder.class)
  public record Wrapped(@Consistent Address address) {

    public static class Builder {
      private Address given;

      @JsonUnwrapped
      public Builder withAddress(Address address) {
        this.given = address;
        return this;
      }

      public Wrapped build() {
        return new Wrapped(given);
      }
    }
  }

  @JsonDeserialize(builder = Located.Builder.class)
  public interface Located {
    @NotNull
    Address getAddress();

    class Builder {
      private Address given;

      @JsonUnwrapped
      public Builder withAddress(Address address) {
        this.given = address;
        return this;
      }

      public Located build() {
        return () -> given;
      }
    }
  }

  @Test
  void can_be_unwrapped_for_an_interface() {
    assertThat(mapper.readValue("{\"city\": \"x\"}", Located.class).getAddress())
        .isEqualTo(new Address("x"));
    assertSchema(
        constrained.forReading(Located.class),
        """
        {"type": "object", "properties": {"city": {"type": "string"}}}
        """);
  }

  @JsonDeserialize(builder = FullyNamed.Builder.class)
  public static class FullyNamed {
    @NotNull
    @Size(max = 3)
    private final String fullName;

    private FullyNamed(String fullName) {
      this.fullName = fullName;
    }

    public String getFullName() {
      return fullName;
    }

    public static class Builder {
      private String given;

      @JsonProperty("fullName")
      public Builder withName(String name) {
        this.given = name;
        return this;
      }

      public FullyNamed build() {
        return new FullyNamed(given);
      }
    }
  }

  @Test
  void are_the_types_own_ones_the_mapper_calls_the_same() {
    assertThat(mapper.readValue("{\"fullName\": \"a\"}", FullyNamed.class).getFullName())
        .isEqualTo("a");
    assertSchema(
        constrained.forReading(FullyNamed.class),
        """
        {"type": "object",
         "properties": {"fullName": {"type": "string", "maxLength": 3}},
         "required": ["fullName"]}
        """);
  }

  @JsonDeserialize(builder = Swapped.Builder.class)
  public record Swapped(@Size(max = 1) String first, @Size(max = 2) String second) {

    public static class Builder {
      private String one;
      private String two;

      @JsonProperty("second")
      public Builder withFirst(String first) {
        this.one = first;
        return this;
      }

      @JsonProperty("third")
      public Builder withSecond(String second) {
        this.two = second;
        return this;
      }

      public Swapped build() {
        return new Swapped(one, two);
      }
    }
  }

  @Test
  void are_the_types_own_by_the_builders_name_first() {
    assertThat(mapper.readValue("{\"second\": \"a\", \"third\": \"b\"}", Swapped.class))
        .isEqualTo(new Swapped("a", "b"));
    assertSchema(
        constrained.forReading(Swapped.class),
        """
        {"type": "object",
         "properties": {
           "second": {"type": "string", "maxLength": 1},
           "third": {"type": "string", "maxLength": 2}}}
        """);
  }

  @JsonDeserialize(builder = Text.Builder.class)
  public record Text(@JsonValue @Size(max = 3) String text) {

    public static class Builder {
      private String given;

      public Builder withText(String text) {
        this.given = text;
        return this;
      }

      public Text build() {
        return new Text(given);
      }
    }
  }

  @JsonDeserialize(builder = Tags.Builder.class)
  public static class Tags extends ArrayList<Address> {
    private static final long serialVersionUID = 1L;

    public static class Builder {
      private String given;

      public Builder withName(@Size(max = 3) String name) {
        this.given = name;
        return this;
      }

      public Tags build() {
        Tags tags = new Tags();
        tags.add(new Address(given));
        return tags;
      }
    }
  }

  @Test
  void are_of_an_object_though_the_type_is_written_as_something_else() {
    assertThat(mapper.readValue("{\"text\": \"a\"}", Text.class)).isEqualTo(new Text("a"));
    assertThat(mapper.readValue("{\"name\": \"a\"}", Tags.class)).containsExactly(new Address("a"));
    assertSchema(
        constrained.forReading(Text.class),
        """
        {"type": "object", "properties": {"text": {"type": "string", "maxLength": 3}}}
        """);
    assertSchema(
        constrained.forReading(Tags.class),
        """
        {"type": "object", "properties": {"name": {"type": "string", "maxLength": 3}}}
        """);
    assertSchema(
        constrained.forWriting(Text.class),
        """
        {"type": "string", "maxLength": 3}
        """);
  }

  @JsonDeserialize(builder = Nicknamed.Builder.class)
  public record Nicknamed(
      String nick, @JsonProperty(access = JsonProperty.Access.READ_ONLY) String kind) {

    public static class Builder {
      private @Nullable String nick;
      private String kind;

      public Builder withNick(String nick) {
        this.nick = nick;
        return this;
      }

      public Builder withKind(String kind) {
        this.kind = kind;
        return this;
      }

      public Nicknamed build() {
        return new Nicknamed(nick, kind);
      }
    }
  }

  @Test
  void can_be_null_when_the_builders_field_can_and_are_never_read_only() {
    assertThat(mapper.readValue("{\"nick\": null, \"kind\": \"a\"}", Nicknamed.class))
        .isEqualTo(new Nicknamed(null, "a"));
    assertSchema(
        JsonSchemas.builder(mapper).requireProperties().build().forReading(Nicknamed.class),
        """
        {"type": "object",
         "properties": {"nick": {"type": ["string", "null"]}, "kind": {"type": "string"}},
         "required": ["kind"]}
        """);
    assertSchema(
        schemas.forWriting(Nicknamed.class),
        """
        {"type": "object",
         "properties": {"nick": {"type": "string"}, "kind": {"type": "string", "readOnly": true}}}
        """);
  }

  @JsonDeserialize(builder = Shuffled.Builder.class)
  public record Shuffled(@Size(max = 1) String first, @Size(max = 2) String second) {

    public static class Builder {
      private String one;
      private String two;

      @JsonProperty("second")
      public Builder withFirst(String value) {
        this.one = value;
        return this;
      }

      @JsonProperty("other")
      public Builder withOther(String value) {
        this.two = value;
        return this;
      }

      public Shuffled build() {
        return new Shuffled(one, two);
      }
    }
  }

  @JsonDeserialize(builder = Crossed.Builder.class)
  public record Crossed(@Size(max = 2) String second) {

    public static class Builder {
      private String one;
      private String two;

      @JsonProperty("second")
      public Builder withAny(String value) {
        this.one = value;
        return this;
      }

      @JsonProperty("third")
      public Builder withSecond(String value) {
        this.two = value;
        return this;
      }

      public Crossed build() {
        return new Crossed(one + two);
      }
    }
  }

  @JsonDeserialize(builder = Aliased.Builder.class)
  public record Aliased(String fullName, String shortName) {

    @Override
    public @Nullable String fullName() {
      return fullName;
    }

    public static class Builder {
      private String one;
      private String two;

      @JsonProperty("fullName")
      public Builder withName(String value) {
        this.one = value;
        return this;
      }

      @JsonProperty("shortName")
      public Builder withNick(@Nullable String value) {
        this.two = value;
        return this;
      }

      public Aliased build() {
        return new Aliased(one, two);
      }
    }
  }

  @JsonDeserialize(builder = Described.Builder.class)
  public record Described(@Schema(description = "own") String name) {

    public static class Builder {
      private String one;
      private String two;

      @JsonProperty("name")
      public Builder withName(@Schema(description = "given") String value) {
        this.one = value;
        return this;
      }

      public Described build() {
        return new Described(one + two);
      }
    }
  }

  @Test
  void are_matched_to_the_types_own_by_name_and_then_by_what_the_mapper_calls_them() {
    assertThat(mapper.readValue("{\"second\": \"a\", \"other\": \"b\"}", Shuffled.class))
        .isEqualTo(new Shuffled("a", "b"));
    assertThat(mapper.readValue("{\"second\": \"a\", \"third\": \"b\"}", Crossed.class))
        .isEqualTo(new Crossed("ab"));
    assertSchema(
        constrained.forReading(Shuffled.class),
        """
        {"type": "object",
         "properties": {"second": {"type": "string", "maxLength": 1}, "other": {"type": "string"}}}
        """);
    assertSchema(
        constrained.forReading(Crossed.class),
        """
        {"type": "object",
         "properties": {"second": {"type": "string"}, "third": {"type": "string", "maxLength": 2}}}
        """);
  }

  @Test
  void can_be_null_when_either_side_of_a_renamed_one_can() {
    assertThat(mapper.readValue("{\"fullName\": null, \"shortName\": null}", Aliased.class))
        .isEqualTo(new Aliased(null, null));
    assertSchema(
        schemas.forReading(Aliased.class),
        """
        {"type": "object",
         "properties": {
           "fullName": {"type": ["string", "null"]}, "shortName": {"type": ["string", "null"]}}}
        """);
  }

  @Test
  void are_described_by_the_types_own_field_first() {
    assertSchema(
        constrained.forReading(Described.class),
        """
        {"type": "object", "properties": {"name": {"type": "string", "description": "own"}}}
        """);
  }

  @JsonDeserialize(builder = Constant.Builder.class)
  public record Constant(@JsonValue String text) {

    public static class Builder {
      public Constant build() {
        return new Constant("always");
      }
    }
  }

  @Test
  void can_be_none_though_the_type_is_written_as_a_value() {
    assertThat(mapper.readValue("{}", Constant.class)).isEqualTo(new Constant("always"));
    assertSchema(schemas.forReading(Constant.class), "{\"type\": \"object\", \"properties\": {}}");
  }

  @JsonDeserialize(builder = Counted.Builder.class)
  public record Counted(Integer total) {

    public static class Builder {
      private static @Nullable Integer count;

      private Integer given;

      public Builder withCount(Integer count) {
        this.given = count;
        return this;
      }

      public Counted build() {
        return new Counted(count == null ? given : count);
      }
    }
  }

  @Test
  void are_not_described_by_a_static_field() {
    assertThat(mapper.readValue("{\"count\": 4}", Counted.class)).isEqualTo(new Counted(4));
    assertSchema(
        constrained.forReading(Counted.class),
        """
        {"type": "object", "properties": {"count": {"type": "integer"}}}
        """);
  }

  @JsonDeserialize(builder = Coded.Builder.class)
  public static class Coded {
    private final String coded;

    private Coded(String coded) {
      this.coded = coded;
    }

    @JsonValue
    @NotNull
    @Size(max = 2)
    public String getCode() {
      return coded;
    }

    public static class Builder {
      private String given;

      public Builder withCode(String code) {
        this.given = code;
        return this;
      }

      public Coded build() {
        return new Coded(given);
      }
    }
  }

  @JsonDeserialize(builder = Issued.Builder.class)
  public static class Issued {
    private final LocalDate coded;

    private Issued(LocalDate coded) {
      this.coded = coded;
    }

    @JsonValue
    @Past
    public LocalDate getCode() {
      return coded;
    }

    public static class Builder {
      private LocalDate given;

      public Builder withCode(LocalDate code) {
        this.given = code;
        return this;
      }

      public Issued build() {
        return new Issued(given);
      }
    }
  }

  @JsonDeserialize(builder = Spoken.Builder.class)
  public static class Spoken {

    @JsonValue
    @Size(max = 2)
    public String asText() {
      return "";
    }

    public static class Builder {
      public Spoken build() {
        return new Spoken();
      }
    }
  }

  @Test
  void are_constrained_by_the_getter_the_type_is_written_as() {
    assertThat(mapper.readValue("{\"code\": \"a\"}", Coded.class).getCode()).isEqualTo("a");
    assertSchema(
        constrained.forReading(Coded.class),
        """
        {"type": "object",
         "properties": {"code": {"type": "string", "maxLength": 2}},
         "required": ["code"]}
        """);
  }

  @JsonDeserialize(builder = Entries.Builder.class)
  public static class Entries<K, V> extends HashMap<K, V> {
    private static final long serialVersionUID = 1L;

    public static class Builder<K, V> {
      private final Entries<K, V> entries = new Entries<>();
      private K given;

      public Builder<K, V> withKey(K key) {
        this.given = key;
        return this;
      }

      public Builder<K, V> withValue(V value) {
        entries.put(given, value);
        return this;
      }

      public Entries<K, V> build() {
        return entries;
      }
    }
  }

  public record Holder(Entries<String, Integer> entries, List<Entries<String, Integer>> all) {}

  public record KeyHolder(Entries<@Size(max = 2) String, Integer> entries) {}

  public record ValueHolder(Entries<String, @Max(2) Integer> entries) {}

  @Test
  void are_all_that_a_map_has_as_a_member() {
    String json = "{\"entries\": {\"key\": \"a\", \"value\": 1}, \"all\": [{}]}";
    assertThat(mapper.readValue(json, Holder.class).entries()).isEqualTo(Map.of("a", 1));
    JsonNode properties = constrained.forReading(Holder.class);
    assertThat(properties.findValues("additionalProperties")).isEmpty();
    assertThat(properties.findValues("propertyNames")).isEmpty();
    assertSchema(
        constrained.forReading(new TypeRef<Entries<String, Integer>>() {}),
        """
        {"type": "object",
         "properties": {"key": {"type": "string"}, "value": {"type": "integer"}}}
        """);
  }

  @JsonDeserialize(builder = Captioned.Builder.class)
  @Schema(title = "A title", description = "A text")
  public record Captioned(@JsonValue String text) {

    public static class Builder {
      private String given;

      public Builder withText(String text) {
        this.given = text;
        return this;
      }

      public Captioned build() {
        return new Captioned(given);
      }
    }
  }

  @Test
  void go_with_what_is_said_of_a_type_that_is_written_as_a_value() {
    JsonSchemas closed =
        JsonSchemas.builder(mapper)
            .annotations(new OpenApiAnnotations())
            .configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
            .build();
    assertSchema(
        closed.forReading(Captioned.class),
        """
        {"type": "object",
         "title": "A title",
         "description": "A text",
         "properties": {"text": {"type": "string"}},
         "additionalProperties": false}
        """);
  }

  @JsonDeserialize(builder = Level.Builder.class)
  public enum Level {
    LOW,
    HIGH;

    public static class Builder {
      private int given;

      public Builder withRank(int rank) {
        this.given = rank;
        return this;
      }

      public Level build() {
        return values()[given];
      }
    }
  }

  @Test
  void are_of_an_object_for_an_enum() {
    assertThat(mapper.readValue("{\"rank\": 1}", Level.class)).isEqualTo(Level.HIGH);
    assertSchema(
        schemas.forReading(Level.class),
        """
        {"type": "object", "properties": {"rank": {"type": "integer"}}}
        """);
  }

  @JsonDeserialize(builder = Sealed.Builder.class)
  public static class Sealed {
    @NotNull
    @Size(max = 3)
    private final String fullName;

    private Sealed(String fullName) {
      this.fullName = fullName;
    }

    public String shown() {
      return fullName;
    }

    public static class Builder {
      private String given;

      @JsonProperty("fullName")
      public Builder withName(String name) {
        this.given = name;
        return this;
      }

      public Sealed build() {
        return new Sealed(given);
      }
    }
  }

  @Test
  void are_the_types_own_by_the_name_of_a_field_only_the_type_uses() {
    assertThat(mapper.readValue("{\"fullName\": \"a\"}", Sealed.class).shown()).isEqualTo("a");
    assertSchema(
        constrained.forReading(Sealed.class),
        """
        {"type": "object",
         "properties": {"fullName": {"type": "string", "maxLength": 3}},
         "required": ["fullName"]}
        """);
  }

  @JsonDeserialize(builder = Marked.Builder.class)
  public record Marked(@JsonProperty("full_name") @Size(max = 3) String label) {

    public static class Builder {
      private String given;

      @JsonProperty("full_name")
      public Builder withName(String name) {
        this.given = name;
        return this;
      }

      public Marked build() {
        return new Marked(given);
      }
    }
  }

  @Test
  void are_the_types_own_ones_both_name_for_the_mapper() {
    assertThat(mapper.readValue("{\"full_name\": \"a\"}", Marked.class)).isEqualTo(new Marked("a"));
    assertSchema(
        constrained.forReading(Marked.class),
        """
        {"type": "object", "properties": {"full_name": {"type": "string", "maxLength": 3}}}
        """);
  }

  public record Counts(Map<String, Integer> counts) {}

  @Test
  void leave_your_own_settings_for_the_values_of_a_map_alone() {
    JsonSchemas own =
        JsonSchemas.builder(mapper)
            .configure(
                config -> config.forFields().withAdditionalPropertiesResolver(_ -> String.class))
            .build();
    assertSchema(
        own.forReading(Counts.class),
        """
        {"type": "object",
         "properties": {
           "counts": {
             "allOf": [
               {"type": "object", "additionalProperties": {"type": "integer"}},
               {"additionalProperties": {"type": "string"}}]}}}
        """);
  }

  @JsonDeserialize(builder = Fluent.Builder.class)
  public interface Fluent {
    @JsonProperty
    @Size(max = 2)
    String text();

    class Builder {
      private String given;

      public Builder withText(String text) {
        this.given = text;
        return this;
      }

      public Fluent build() {
        return () -> given;
      }
    }
  }

  @Test
  void are_constrained_by_a_getter_only_the_mapper_knows() {
    assertThat(mapper.readValue("{\"text\": \"a\"}", Fluent.class).text()).isEqualTo("a");
    assertSchema(
        constrained.forReading(Fluent.class),
        """
        {"type": "object", "properties": {"text": {"type": "string", "maxLength": 2}}}
        """);
  }

  @JsonDeserialize(builder = ScoresBuilder.class)
  public record Scores<T>(List<T> scores) {}

  public static class ScoresBuilder {
    private List<Integer> given;

    public ScoresBuilder withScores(List<Integer> scores) {
      this.given = scores;
      return this;
    }

    public Scores<Integer> build() {
      return new Scores<>(given);
    }
  }

  @Test
  void have_the_builders_own_types_when_it_has_no_type_parameters() {
    assertSchema(
        schemas.forReading(new TypeRef<Scores<Integer>>() {}),
        """
        {"type": "object",
         "properties": {"scores": {"type": "array", "items": {"type": "integer"}}}}
        """);
  }

  @Test
  void have_no_type_arguments_when_the_mapper_does_not_pass_them_on() {
    ObjectMapper raw =
        JsonMapper.builder().disable(MapperFeature.INFER_BUILDER_TYPE_BINDINGS).build();

    assertSchema(
        JsonSchemas.create(raw).forReading(new TypeRef<Listing<LocalDate>>() {}),
        """
        {"type": "object", "properties": {"items": {"type": "array", "items": {}}}}
        """);
  }

  @JsonDeserialize(builder = Tree.Builder.class)
  public static class Tree {
    private final Tree left;

    private Tree(Tree left) {
      this.left = left;
    }

    public int depth() {
      return left == null ? 1 : 1 + left.depth();
    }

    public static class Builder {
      private Tree one;

      public Builder withLeft(Tree left) {
        this.one = left;
        return this;
      }

      public Tree build() {
        return new Tree(one);
      }
    }
  }

  @Test
  void can_be_of_the_type_itself() {
    assertThat(mapper.readValue("{\"left\": {}}", Tree.class).depth()).isEqualTo(2);
    assertThat(schemas.forReading(Tree.class).toString())
        .contains("\"properties\":{\"left\":{\"$ref\":");
  }

  @JsonDeserialize(builder = Housed.Builder.class)
  public static class Housed {
    private final Person tenant;

    private Housed(Person tenant) {
      this.tenant = tenant;
    }

    public Person who() {
      return tenant;
    }

    public static class Builder {
      private Person given;

      @JsonUnwrapped(prefix = "tenant_")
      public Builder withTenant(Person tenant) {
        this.given = tenant;
        return this;
      }

      public Housed build() {
        return new Housed(given);
      }
    }
  }

  @Test
  void can_be_unwrapped() {
    String json = "{\"tenant_name\": \"Al\", \"tenant_age\": 3}";
    assertThat(mapper.readValue(json, Housed.class).who().getAge()).isEqualTo(3);
    assertSchema(
        schemas.forReading(Housed.class),
        """
        {"type": "object",
         "properties": {"tenant_name": {"type": "string"}, "tenant_age": {"type": "integer"}}}
        """);
  }

  @JsonDeserialize(builder = Born.Builder.class)
  public record Born(@Past LocalDate on) {

    public static class Builder {
      private LocalDate day;

      public Builder withOn(LocalDate on) {
        this.day = on;
        return this;
      }

      public Born build() {
        return new Born(day);
      }
    }
  }

  @Test
  void with_a_constraint_a_schema_cannot_enforce_are_refused() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> constrained.forReading(Born.class))
        .withMessageContaining("@Past");
  }

  public static class Outsider {
    private final String word;

    private Outsider(String word) {
      this.word = word;
    }

    public String said() {
      return word;
    }
  }

  @JsonDeserialize(builder = OutsiderBuilder.class)
  public interface OutsiderMixin {}

  public static class OutsiderBuilder {
    private String word;

    public OutsiderBuilder withWord(String word) {
      this.word = word;
      return this;
    }

    public Outsider build() {
      return new Outsider(word);
    }
  }

  @Test
  void are_found_when_a_mixin_names_the_builder() {
    ObjectMapper mixed = JsonMapper.builder().addMixIn(Outsider.class, OutsiderMixin.class).build();

    assertThat(mixed.readValue("{\"word\": \"hi\"}", Outsider.class).said()).isEqualTo("hi");
    assertSchema(
        JsonSchemas.create(mixed).forReading(Outsider.class),
        "{\"type\": \"object\", \"properties\": {\"word\": {\"type\": \"string\"}}}");
  }
}
