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
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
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

    public static class Builder<B> extends ItemsBuilder<B> {
      public Page<B> build() {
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

    public static class Builder<B> extends ItemsBuilder<B> {
      public Listing<B> build() {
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
