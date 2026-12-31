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

import com.fasterxml.jackson.annotation.JacksonInject;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.json.JsonMapper;

/** Constraints on what the mapper has no property for, which no schema could enforce. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UnlinkedConstraintsTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final JsonSchemas schemas =
      JsonSchemas.builder(mapper).annotations(new JakartaValidationAnnotations()).build();

  public static class OtherName {
    @Size(max = 3)
    private String n;

    public String getName() {
      return n;
    }

    public void setName(String name) {
      this.n = name;
    }
  }

  public static class Unread {
    public String name;

    private List<@Size(max = 3) String> notes;

    public String shown() {
      return name + notes;
    }
  }

  public static class Named {
    @Size(max = 3)
    protected String name;
  }

  public static class Shadowing extends Named {
    private String name;

    public String getName() {
      return name;
    }

    public void setName(String name) {
      this.name = name;
    }
  }

  public static class AnyMethod {
    @Size(max = 1)
    private final Map<String, Integer> extra = new HashMap<>();

    @JsonAnyGetter
    public Map<String, Integer> getExtra() {
      return extra;
    }

    @JsonAnySetter
    public void put(String key, Integer value) {
      extra.put(key, value);
    }
  }

  public static class AnyGetter {
    private final Map<String, Integer> extra = new HashMap<>();

    @JsonAnyGetter
    @Size(max = 1)
    public Map<String, Integer> getExtra() {
      return extra;
    }

    @JsonAnySetter
    public void put(String key, Integer value) {
      extra.put(key, value);
    }
  }

  public static class AnyField {
    @JsonAnySetter @JsonAnyGetter public Map<String, @Max(2) Integer> extra;
  }

  public record AnyComponent(
      String name, @JsonAnySetter @JsonAnyGetter @Size(max = 1) Map<String, Integer> extra) {}

  public static class Values {
    @Size(max = 3)
    private final List<String> items;

    public Values(List<String> items) {
      this.items = items;
    }

    @JsonValue
    public List<String> getItems() {
      return items;
    }
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        OtherName.class,
        Unread.class,
        Shadowing.class,
        AnyMethod.class,
        AnyGetter.class,
        AnyField.class,
        AnyComponent.class,
        Values.class
      })
  void are_refused_in_either_direction(Class<?> type) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(type))
        .withMessageContaining("the mapper has no property for");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forWriting(type))
        .withMessageContaining("the mapper has no property for");
  }

  public static class AnyParameter {
    private final Map<String, Integer> extra = new HashMap<>();

    @JsonAnyGetter
    public Map<String, Integer> all() {
      return extra;
    }

    @JsonAnySetter
    public void put(@Size(max = 2) String key, @Max(2) Integer value) {
      extra.put(key, value);
    }
  }

  @Test
  void on_the_parameters_of_an_any_setter_or_creator_are_refused_when_read() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(AnyParameter.class))
        .withMessageContaining("@Size");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(AnyCreator.class))
        .withMessageContaining("the mapper has no property for");
    assertThat(schemas.forWriting(AnyParameter.class).path("type").asString()).isEqualTo("object");
  }

  public static class AnyCreator {
    private final Map<String, Integer> kept;

    @JsonCreator
    public AnyCreator(
        @JsonProperty("name") String name,
        @JsonAnySetter @Size(max = 1) Map<String, Integer> rest) {
      this.kept = name == null ? Map.of() : rest;
    }

    public int size() {
      return kept.size();
    }
  }

  @JsonDeserialize(builder = Built.Builder.class)
  public record Built(String name) {

    public static class Builder {
      @Size(max = 3)
      private String n;

      public Builder withName(String name) {
        this.n = name;
        return this;
      }

      public Built build() {
        return new Built(n);
      }
    }
  }

  @JsonDeserialize(builder = Gathered.Builder.class)
  public record Gathered(Map<String, Integer> all) {

    public static class Builder {
      @Size(max = 3)
      private final Map<String, Integer> kept = new HashMap<>();

      @JsonAnySetter
      public void keep(String key, Integer value) {
        kept.put(key, value);
      }

      public Gathered build() {
        return new Gathered(kept);
      }
    }
  }

  @JsonDeserialize(builder = Kept.Builder.class)
  public static class Kept {
    @Size(max = 3)
    private final String label;

    private Kept(String label) {
      this.label = label;
    }

    public String shown() {
      return label;
    }

    public static class Builder {
      private String name;

      public Builder withName(String name) {
        this.name = name;
        return this;
      }

      public Kept build() {
        return new Kept(name);
      }
    }
  }

  @ParameterizedTest
  @ValueSource(classes = {Built.class, Gathered.class, Kept.class})
  void of_a_builder_or_what_it_builds_are_refused(Class<?> type) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(type))
        .withMessageContaining("the mapper has no property for");
  }

  @Test
  void name_the_field() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(OtherName.class))
        .withMessage(
            "Cannot describe 'n' of %s, which the mapper has no property for: @Size is where a JSON"
                + " Schema can't express it, so nothing would enforce it",
            OtherName.class.getName());
  }

  @Test
  void are_left_out_when_something_else_enforces_them() {
    JsonSchemas elsewhere =
        JsonSchemas.builder(mapper)
            .annotations(JakartaValidationAnnotations.enforcedElsewhere())
            .build();
    assertThat(elsewhere.forReading(OtherName.class).at("/properties/name/type").asString())
        .isEqualTo("string");
  }

  @JsonIgnoreProperties("listed")
  public static class LeftOut {
    public String name;

    @JsonIgnore @NotNull private String ignored;

    @NotNull private String listed;

    @NotNull private transient String cached;

    @JacksonInject @NotNull private String injected;

    @NotNull private String computed;

    @NotNull private String hidden;

    private static List<@NotNull String> shared;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @NotNull
    private String written;

    public String getComputed() {
      return computed + ignored + listed + cached + injected + shared + written;
    }

    @JsonIgnore
    public String getHidden() {
      return hidden;
    }
  }

  @Test
  void on_a_field_left_out_on_purpose_are_not_looked_at() {
    JsonNode schema = schemas.forReading(LeftOut.class);
    assertThat(schema.path("properties").propertyNames()).containsExactly("name");
  }

  public static class AnyBesides {
    @JsonAnySetter public Map<String, Integer> extra;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @NotNull
    public String written;
  }

  @Test
  void on_a_field_left_out_beside_an_any_setter_are_not_looked_at() {
    assertThat(schemas.forReading(AnyBesides.class).path("type").asString()).isEqualTo("object");
  }

  public record AnyNamed(String name, @JsonAnySetter Map<String, Integer> extra) {}

  @Test
  void what_an_any_setter_holds_is_no_property() {
    assertThat(mapper.readValue("{\"name\": \"a\", \"b\": 1}", AnyNamed.class))
        .isEqualTo(new AnyNamed("a", Map.of("b", 1)));
    assertThat(schemas.forReading(AnyNamed.class).path("properties").propertyNames())
        .containsExactly("name");
  }

  public static class NamedByAnnotation {
    @JsonProperty("label")
    @Size(max = 3)
    private String lbl;

    @NotNull
    @Size(min = 1)
    public String getLabel() {
      return lbl;
    }

    public void setLabel(String label) {
      this.lbl = label;
    }
  }

  public static class NamedAsWritten {
    @Size(max = 3)
    private String lbl;

    @JsonProperty("lbl")
    @NotNull
    @Size(min = 1)
    public String getLabel() {
      return lbl;
    }

    @JsonProperty("lbl")
    public void setLabel(String label) {
      this.lbl = label;
    }
  }

  @JsonDeserialize(builder = BuiltByAnnotation.Builder.class)
  public record BuiltByAnnotation(String label) {

    public static class Builder {
      @JsonProperty("label")
      @Size(min = 1, max = 3)
      @NotNull
      private String lbl;

      public Builder withLabel(String label) {
        this.lbl = label;
        return this;
      }

      public BuiltByAnnotation build() {
        return new BuiltByAnnotation(lbl);
      }
    }
  }

  @ParameterizedTest
  @CsvSource({"NamedByAnnotation, label", "NamedAsWritten, lbl", "BuiltByAnnotation, label"})
  void on_a_field_the_mapper_links_by_another_name_count(String type, String property)
      throws ClassNotFoundException {
    Class<?> linked = Class.forName(UnlinkedConstraintsTest.class.getName() + "$" + type);
    assertThat(mapper.readValue("{\"%s\": \"abc\"}".formatted(property), linked))
        .satisfies(read ->
            assertThat(mapper.valueToTree(read).path(property).asString()).isEqualTo("abc"));
    assertThat(mapper.readTree(schemas.forReading(linked).toString()))
        .isEqualTo(
            mapper.readTree(
                "{\"type\":\"object\",\"properties\":{\"%s\":{\"type\":\"string\",\"minLength\":1,\"maxLength\":3}},\"required\":[\"%s\"]}"
                    .formatted(property, property)));
  }

  @ParameterizedTest
  @ValueSource(classes = {NamedByAnnotation.class, NamedAsWritten.class})
  void on_a_field_the_mapper_links_by_another_name_count_when_written(Class<?> type) {
    JsonNode property = schemas.forWriting(type).path("properties").iterator().next();
    assertThat(mapper.readTree(property.toString()))
        .isEqualTo(mapper.readTree("{\"type\":\"string\",\"minLength\":1,\"maxLength\":3}"));
  }

  public static class NullableGetter {
    @JsonProperty("label")
    private String lbl;

    @Nullable
    public String getLabel() {
      return lbl;
    }
  }

  @Test
  void a_nullable_getter_of_a_field_by_another_name_may_be_null() {
    assertThat(schemas.forWriting(NullableGetter.class).at("/properties/label/type"))
        .hasToString("[\"string\",\"null\"]");
  }

  public static class TwoFields {
    @Size(max = 3)
    private String name;

    @Size(max = 5)
    private String title;

    @JsonProperty("title")
    public void setName(String name) {
      this.name = name;
    }

    public String shown() {
      return name + title;
    }
  }

  @Test
  void on_a_field_that_only_shares_a_property_name_are_refused() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> schemas.forReading(TwoFields.class))
        .withMessageContaining("'title' of");
  }

  @JsonDeserialize(builder = OtherTag.Builder.class)
  public static class OtherTag {
    @JsonProperty("label")
    @Size(max = 3)
    private final String lbl;

    private OtherTag(String label) {
      this.lbl = label;
    }

    public String getLabel() {
      return lbl;
    }

    public static class Builder {
      private String label;

      @JsonProperty("tag")
      public Builder withLabel(String label) {
        this.label = label;
        return this;
      }

      public OtherTag build() {
        return new OtherTag(label);
      }
    }
  }

  @JsonDeserialize(builder = OnGetter.Builder.class)
  public static class OnGetter {
    private final String[] kept;

    private OnGetter(String label) {
      this.kept = new String[] {label};
    }

    @JsonProperty("label")
    @Size(max = 3)
    public String getLbl() {
      return kept[0];
    }

    public static class Builder {
      private String label;

      public Builder withLabel(String label) {
        this.label = label;
        return this;
      }

      public OnGetter build() {
        return new OnGetter(label);
      }
    }
  }

  @Test
  void of_what_a_builder_builds_count_whichever_name_they_share() {
    assertThat(schemas.forReading(OtherTag.class).at("/properties/tag/maxLength").asInt())
        .isEqualTo(3);
    assertThat(schemas.forReading(OnGetter.class).at("/properties/label/maxLength").asInt())
        .isEqualTo(3);
  }

  public static class NoField {
    private final Map<String, String> kept = new HashMap<>();

    @JsonProperty("title")
    @Size(max = 3)
    public String getLabel() {
      return kept.get("label");
    }

    @JsonProperty("title")
    public void setName(String name) {
      kept.put("label", name);
    }
  }

  @Test
  void on_a_getter_named_unlike_its_setter_count_when_written() {
    assertThat(schemas.forWriting(NoField.class).at("/properties/title/maxLength").asInt())
        .isEqualTo(3);
    assertThat(schemas.forReading(NoField.class).at("/properties/title/maxLength").asInt())
        .isEqualTo(3);
  }

  @JsonDeserialize(builder = Unrelated.Builder.class)
  public static class Unrelated {
    @JsonProperty("other")
    @Size(max = 3)
    private final String first;

    private Unrelated(String label) {
      this.first = label;
    }

    public static class Builder {
      private String label;

      public Builder withLabel(String label) {
        this.label = label;
        return this;
      }

      public Unrelated build() {
        return new Unrelated(label);
      }
    }
  }

  @Test
  void on_a_field_of_another_property_do_not_count() {
    assertThat(schemas.forReading(Unrelated.class).path("properties"))
        .hasToString("{\"label\":{\"type\":\"string\"}}");
  }

  public static class Cached {
    private transient int lbl;

    @JsonProperty("lbl")
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    public int getLabel() {
      return lbl;
    }
  }

  @Test
  void the_getter_of_a_transient_field_by_another_name_is_described_as_written() {
    assertThat(mapper.valueToTree(new Cached()).path("lbl").isString()).isTrue();
    assertThat(schemas.forWriting(Cached.class).at("/properties/lbl/type").asString())
        .isEqualTo("string");
  }
}
