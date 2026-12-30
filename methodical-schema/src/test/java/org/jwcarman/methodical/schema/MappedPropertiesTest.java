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
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonRawValue;
import com.github.victools.jsonschema.generator.CustomPropertyDefinition;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.ser.std.ToStringSerializer;
import tools.jackson.databind.util.StdConverter;

/** Properties the mapper reads or writes by another type or format than their field's. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MappedPropertiesTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final JsonSchemas schemas = JsonSchemas.create(mapper);
  private final JsonSchemas strict = JsonSchemas.builder(mapper).requireProperties().build();
  private final JsonSchemas constrained =
      JsonSchemas.builder(mapper).annotations(new JakartaValidationAnnotations()).build();

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  public static class Written {
    private String nick;
    private List<String> items = List.of("a");
    private ArrayList<String> narrow = new ArrayList<>();
    private Object wide = 1;
    private String exact = "";
    private int count;
    private List<String> same = List.of();

    public Optional<String> getNick() {
      return Optional.ofNullable(nick);
    }

    public int getItems() {
      return items.size();
    }

    public Collection<String> getNarrow() {
      return narrow;
    }

    public Object getExact() {
      return exact;
    }

    public String getWide() {
      return wide.toString();
    }

    public @Nullable Integer getCount() {
      return count == 0 ? null : count;
    }

    public List<Integer> getSame() {
      return same.stream().map(String::length).toList();
    }
  }

  @Test
  void are_written_by_their_getters_type() {
    assertSchema(
        strict.forWriting(Written.class),
        """
        {
          "type": "object",
          "properties": {
            "count": {"type": ["integer", "null"]},
            "exact": {"type": "string"},
            "items": {"type": "integer"},
            "narrow": {"type": "array", "items": {"type": "string"}},
            "nick": {"type": ["string", "null"]},
            "same": {"type": "array", "items": {"type": "integer"}},
            "wide": {"type": "string"}
          },
          "required": ["exact", "items", "narrow", "same", "wide"]
        }
        """);
  }

  public static class Read {
    private final List<String> tags;
    private final Optional<String> nick;
    private int count;

    @JsonCreator
    public Read(@JsonProperty("tags") String tags, @JsonProperty("nick") String nick) {
      this.tags = List.of(tags.split(","));
      this.nick = Optional.ofNullable(nick);
    }

    public void setCount(String count) {
      this.count = Integer.parseInt(count);
    }

    public int getCount() {
      return count;
    }

    public String summary() {
      return tags + " " + nick + " " + count;
    }
  }

  @Test
  void are_read_by_the_type_of_the_parameter_they_are_given_to() {
    assertSchema(
        strict.forReading(Read.class),
        """
        {
          "type": "object",
          "properties": {
            "count": {"type": "string"},
            "nick": {"type": ["string", "null"]},
            "tags": {"type": "string"}
          },
          "required": ["count", "tags"]
        }
        """);
  }

  /** The mapper itself doesn't look at the field: it is private and has no accessor. */
  public static class Hidden {
    private final @Nullable String value;

    @JsonCreator
    public Hidden(@JsonProperty("value") String value) {
      this.value = value;
    }

    public String shown() {
      return value;
    }
  }

  @Test
  void admit_null_when_only_their_field_says_so() {
    assertSchema(
        strict.forReading(Hidden.class),
        """
        {"type": "object", "properties": {"value": {"type": ["string", "null"]}}}
        """);
  }

  public static class Generic<T> {
    private String values = "";

    public List<T> getValues() {
      return values.isEmpty() ? List.of() : null;
    }

    public void setValues(List<T> values) {
      this.values = values.toString();
    }
  }

  public static class Numbers extends Generic<Integer> {}

  /** Its creator's variable is not the type's own, so it can be anything. */
  public static class Made<T> {
    private String value;

    @JsonCreator
    public static <E> Made<E> of(@JsonProperty("value") List<E> value) {
      Made<E> made = new Made<>();
      made.value = String.valueOf(value);
      return made;
    }

    public String shown() {
      return value;
    }
  }

  @Test
  void of_an_inherited_generic_accessor_are_described_by_its_argument() {
    String numbers = "{\"values\": {\"type\": \"array\", \"items\": {\"type\": \"integer\"}}}";

    assertSchema(schemas.forWriting(Numbers.class).get("properties"), numbers);
    assertSchema(schemas.forReading(Numbers.class).get("properties"), numbers);
    assertSchema(
        schemas.forReading(Made.class).get("properties"),
        "{\"value\": {\"type\": \"array\", \"items\": {}}}");
  }

  enum Color {
    RED
  }

  public static class Hash extends StdConverter<Integer, String> {
    @Override
    public String convert(Integer value) {
      return "#" + value;
    }
  }

  public record Point(int x) {}

  public record Formatted(
      @JsonFormat(pattern = "dd/MM/yyyy") LocalDate pattern,
      @JsonFormat(pattern = "dd/MM/yyyy") List<LocalDate> patterns,
      @JsonFormat(pattern = "dd/MM/yyyy") Map<String, LocalDate> dates,
      @JsonFormat(pattern = "dd/MM/yyyy") @Nullable Optional<LocalDate> maybe,
      @JsonFormat(pattern = "dd/MM/yyyy") @Schema(format = "dd/MM/yyyy") LocalDate described,
      @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate text,
      @JsonFormat(shape = JsonFormat.Shape.NUMBER_INT) LocalDate day,
      @JsonFormat(shape = JsonFormat.Shape.ARRAY) LocalDate parts,
      @JsonFormat(shape = JsonFormat.Shape.NUMBER) Instant instant,
      @JsonFormat(shape = JsonFormat.Shape.NUMBER) Duration duration,
      @JsonFormat(shape = JsonFormat.Shape.BINARY) UUID binary,
      @JsonFormat(shape = JsonFormat.Shape.STRING) int number,
      @JsonProperty(required = true) @JsonFormat(shape = JsonFormat.Shape.STRING) int needed,
      @JsonFormat(shape = JsonFormat.Shape.NUMBER_INT) Color color,
      @JsonFormat(shape = JsonFormat.Shape.ARRAY) Point point,
      @JsonFormat(locale = "fr") LocalDate local,
      @JsonFormat(with = JsonFormat.Feature.WRITE_SINGLE_ELEM_ARRAYS_UNWRAPPED)
          List<Integer> single,
      @JsonSerialize(using = ToStringSerializer.class) long id,
      @JsonSerialize(converter = Hash.class) Integer converted,
      @JsonSerialize(contentUsing = ToStringSerializer.class) List<Integer> contents,
      @JsonRawValue String raw,
      @JsonRawValue(false) String cooked) {}

  private final JsonSchemas described =
      JsonSchemas.builder(mapper).annotations(new OpenApiAnnotations()).build();

  @Test
  void are_written_in_their_own_format() {
    assertSchema(
        described.forWriting(Formatted.class).get("properties"),
        """
        {
          "pattern": {"type": "string"},
          "patterns": {"type": "array", "items": {"type": "string"}},
          "dates": {"type": "object", "additionalProperties": {"type": "string"}},
          "maybe": {"type": ["string", "null"]},
          "described": {"allOf": [{"type": "string"}, {"format": "dd/MM/yyyy"}]},
          "text": {"type": "string", "format": "date"},
          "day": {},
          "parts": {},
          "instant": {"type": "number"},
          "duration": {"type": "number"},
          "binary": {"type": "string"},
          "number": {"type": "string"},
          "needed": {"type": "string"},
          "color": {"type": "number"},
          "point": {},
          "local": {"type": "string", "format": "date"},
          "single": {},
          "id": {"type": "string"},
          "converted": {},
          "contents": {},
          "raw": {},
          "cooked": {"type": "string"}
        }
        """);
  }

  @Test
  void are_read_in_their_pattern_and_else_as_their_type() {
    JsonNode properties = described.forReading(Formatted.class).get("properties");

    assertSchema(properties.get("pattern"), "{\"type\": \"string\"}");
    assertSchema(properties.at("/patterns/items"), "{\"type\": \"string\"}");
    assertSchema(properties.get("day"), "{\"type\": \"string\", \"format\": \"date\"}");
    assertSchema(properties.get("number"), "{\"type\": \"integer\"}");
    assertThat(properties.at("/id/type").asString()).isEqualTo("integer");
    assertSchema(properties.get("raw"), "{\"type\": \"string\"}");
  }

  @JsonSerialize(using = ToStringSerializer.class)
  public record Text(@JsonFormat(shape = JsonFormat.Shape.STRING) int number) {}

  @Test
  void of_a_type_that_is_not_written_by_them_are_no_trouble() {
    assertThat(schemas.forWriting(Text.class).toString()).isNotEmpty();
  }

  public static class ByGetter {
    @JsonFormat(pattern = "dd/MM/yyyy")
    public LocalDate getDay() {
      return LocalDate.EPOCH;
    }

    @JsonSerialize(using = ToStringSerializer.class)
    public int getId() {
      return 1;
    }

    @JsonRawValue
    public @Nullable String getRaw() {
      return null;
    }
  }

  @Test
  void with_only_a_getter_are_too() {
    assertSchema(
        schemas.forWriting(ByGetter.class).get("properties"),
        "{\"day\": {\"type\": \"string\"}, \"id\": {\"type\": \"string\"}, \"raw\": {\"anyOf\": [{\"type\": \"null\"}, {}]}}");
  }

  @Test
  void are_described_by_a_definition_of_your_own_first() {
    JsonSchemas own =
        JsonSchemas.builder(mapper)
            .configure(config ->
                config
                    .forMethods()
                    .withCustomDefinitionProvider((method, context) ->
                        method.getDeclaredName().equals("getId")
                            ? new CustomPropertyDefinition(
                                mapper.createObjectNode().put("type", "string").put("minLength", 1))
                            : null))
            .build();

    assertThat(own.forWriting(ByGetter.class).at("/properties/id/minLength").asInt()).isEqualTo(1);
  }

  public static class Implemented {
    @Schema(implementation = Integer.class)
    private String nick;

    public Optional<String> getNick() {
      return Optional.ofNullable(nick);
    }
  }

  @Test
  void are_described_by_a_type_of_your_own_first() {
    JsonSchemas own =
        JsonSchemas.builder(mapper)
            .configure(config ->
                config
                    .forFields()
                    .withTargetTypeOverridesResolver(
                        field -> List.of(field.getContext().resolve(Boolean.class))))
            .build();

    assertThat(own.forWriting(Implemented.class).at("/properties/nick/type").asString())
        .isEqualTo("boolean");
    assertThat(described.forWriting(Implemented.class).at("/properties/nick/type").asString())
        .isEqualTo("integer");
  }

  public record Capped(@JsonSerialize(using = ToStringSerializer.class) @Max(9) int number) {}

  public static class Joined {
    private Map<@Size(max = 2) String, Integer> ratings = Map.of();

    public String getRatings() {
      return ratings.toString();
    }
  }

  @ParameterizedTest
  @ValueSource(classes = {Capped.class, Joined.class})
  void with_a_constraint_that_does_not_fit_what_is_written_are_refused(Class<?> type) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> constrained.forWriting(type))
        .withMessageStartingWith("Cannot describe field ");
  }

  public static class Short {
    @Size(max = 3)
    private String nick;

    public Optional<String> getNick() {
      return Optional.ofNullable(nick);
    }
  }

  @Test
  void keep_the_constraints_on_their_field() {
    assertSchema(
        constrained.forWriting(Short.class).get("properties"),
        "{\"nick\": {\"type\": [\"string\", \"null\"], \"maxLength\": 3}}");
  }
}
