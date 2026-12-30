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
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import java.lang.reflect.AnnotatedElement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Properties the mapper reads to a setter or a creator, and that no field is named after. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InputPropertiesTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final JsonSchemas schemas = JsonSchemas.create(mapper);
  private final JsonSchemas strict = JsonSchemas.builder(mapper).requireProperties().build();
  private final JsonSchemas constrained =
      JsonSchemas.builder(mapper)
          .annotations(new JakartaValidationAnnotations())
          .annotations(new OpenApiAnnotations())
          .build();

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  /** What the types below hold, under a name that is not the property's. */
  public abstract static class Holder {
    protected Object held;

    public String shown() {
      return String.valueOf(held);
    }
  }

  public static class BySetter extends Holder {
    public void setName(String name) {
      this.held = name;
    }
  }

  public static class BySetterAndGetter extends BySetter {
    public String getName() {
      return shown();
    }
  }

  public static class ByCreator extends Holder {
    @JsonCreator
    public ByCreator(@JsonProperty("name") String name) {
      this.held = name;
    }
  }

  public static class ByCreatorAndGetter extends ByCreator {
    @JsonCreator
    public ByCreatorAndGetter(@JsonProperty("name") String name) {
      super(name);
    }

    public String getName() {
      return shown();
    }
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        BySetter.class,
        BySetterAndGetter.class,
        ByCreator.class,
        ByCreatorAndGetter.class
      })
  void are_described(Class<?> type) {
    String properties = "{\"type\": \"object\", \"properties\": {\"name\": {\"type\": \"string\"}}";

    assertSchema(schemas.forReading(type), properties + "}");
    assertSchema(strict.forReading(type), properties + ", \"required\": [\"name\"]}");
  }

  @Test
  void are_not_written() {
    assertThat(schemas.forWriting(BySetter.class).has("properties")).isFalse();
  }

  public record Point(int x) {}

  public static class Shapes<T> extends Holder {
    @JsonCreator
    public Shapes(
        @JsonProperty("point") Point point,
        @JsonProperty("nullPoint") @Nullable Point nullPoint,
        @JsonProperty("argument") T argument,
        @JsonProperty("maybe") Optional<String> maybe,
        @JsonProperty("orNull") @Nullable String orNull,
        @JsonProperty("count") int count,
        @JsonProperty("day") @JsonFormat(pattern = "dd/MM/yyyy") LocalDate day,
        @JsonProperty(value = "needed", required = true) @Nullable String needed) {
      this.held = List.of(point, nullPoint, argument, maybe, orNull, count, day, needed);
    }
  }

  @Test
  void are_described_as_parameters_are() {
    assertSchema(
        strict.forReading(new TypeRef<Shapes<List<Point>>>() {}),
        """
        {
          "type": "object",
          "properties": {
            "point": {"$ref": "#/$defs/Point"},
            "nullPoint": {"anyOf": [{"$ref": "#/$defs/Point"}, {"type": "null"}]},
            "argument": {"type": "array", "items": {"$ref": "#/$defs/Point"}},
            "maybe": {"type": ["string", "null"]},
            "orNull": {"type": ["string", "null"]},
            "count": {"type": "integer"},
            "day": {"type": "string"},
            "needed": {"type": ["string", "null"]}
          },
          "required": ["point", "argument", "count", "day", "needed"],
          "$defs": {
            "Point": {
              "type": "object",
              "properties": {"x": {"type": "integer"}},
              "required": ["x"]
            }
          }
        }
        """);
  }

  public static class Injected extends Holder {
    @JsonCreator
    public Injected(
        @JsonProperty("user") @JacksonInject String user,
        @JsonProperty("count") @Nullable int count) {
      this.held = user + count;
    }
  }

  @Test
  void are_not_required_when_injected_but_are_when_a_primitive_says_nullable() {
    assertSchema(
        strict.forReading(Injected.class),
        """
        {
          "type": "object",
          "properties": {"user": {"type": "string"}, "count": {"type": "integer"}},
          "required": ["count"]
        }
        """);
  }

  public static class Tree extends Holder {
    public void setNext(@Nullable Tree next) {
      this.held = next;
    }

    public void setKids(List<Tree> kids) {
      this.held = kids;
    }
  }

  @Test
  void can_be_of_the_type_they_are_in() {
    assertSchema(
        schemas.forReading(Tree.class).at("/$defs/Tree/properties"),
        """
        {
          "next": {"anyOf": [{"$ref": "#/$defs/Tree"}, {"type": "null"}]},
          "kids": {"type": "array", "items": {"$ref": "#/$defs/Tree"}}
        }
        """);
  }

  public static class Constrained extends Holder {
    @JsonCreator
    public Constrained(
        @JsonProperty("name") @NotNull @Size(max = 9) @Schema(description = "Who") String name,
        @JsonProperty("tags") List<@Size(max = 3) String> tags,
        @JsonProperty("nick") @NotNull @Nullable String nick,
        @JsonProperty("count") Integer count) {
      this.held = List.of(name, tags, nick, count);
    }

    @NotNull
    @Max(5)
    public Integer getCount() {
      return 1;
    }

    @Size(max = 4)
    public String getName() {
      return shown();
    }
  }

  @Test
  void have_the_keywords_of_their_parameter_and_getter() {
    assertSchema(
        constrained.forReading(Constrained.class),
        """
        {
          "type": "object",
          "properties": {
            "name": {"type": "string", "maxLength": 4, "description": "Who"},
            "tags": {"type": "array", "items": {"type": "string", "maxLength": 3}},
            "nick": {"type": "string"},
            "count": {"type": "integer", "maximum": 5}
          },
          "required": ["name", "nick", "count"]
        }
        """);
  }

  public static class Documented extends Holder {
    public void setName(String name) {
      this.held = name;
    }

    @Schema(description = "Who", example = "Ann")
    public String getName() {
      return shown();
    }

    public void setNick(@Schema(description = "Set") String nick) {
      this.held = nick;
    }

    @Schema(description = "Got", example = "Al")
    public String getNick() {
      return shown();
    }

    public void setCode(@Nullable String code) {
      this.held = code;
    }

    @NotNull
    public String getCode() {
      return shown();
    }
  }

  @Test
  void are_documented_by_their_getter_unless_their_parameter_says_otherwise() {
    assertSchema(
        constrained.forReading(Documented.class),
        """
        {
          "type": "object",
          "properties": {
            "name": {"type": "string", "description": "Who", "examples": ["Ann"]},
            "nick": {"type": "string", "description": "Set", "examples": ["Al"]},
            "code": {"type": "string"}
          },
          "required": ["code"]
        }
        """);
  }

  public static class Conflicting extends Holder {
    public void setCode(
        @Schema(maxLength = 3, pattern = "^a", format = "one", allowableValues = "abc")
            String code) {
      this.held = code;
    }

    @Schema(
        minLength = 2,
        maxLength = 9,
        pattern = "^b",
        format = "two",
        allowableValues = {"abc", "b"})
    public String getCode() {
      return shown();
    }

    public void setCount(@Schema(maximum = "5") int count) {
      this.held = count;
    }

    @Schema(minimum = "1", maximum = "9")
    public int getCount() {
      return 1;
    }

    public void setNick(@Schema(maxLength = 3) Optional<String> nick) {
      this.held = nick;
    }

    @Schema(description = "Nick", maxLength = 9)
    public Optional<String> getNick() {
      return Optional.empty();
    }

    public void setSizes(@Schema(description = "Set") Map<String, Integer> sizes) {
      this.held = sizes;
    }

    @Size(max = 2)
    @Schema(description = "Got")
    public Map<String, Integer> getSizes() {
      return Map.of();
    }

    public void setTags(@ArraySchema(maxItems = 3) List<String> tags) {
      this.held = tags;
    }

    @ArraySchema(minItems = 1, maxItems = 9)
    @Size(max = 2)
    public List<String> getTags() {
      return List.of();
    }
  }

  @Test
  void have_what_their_parameter_says_and_then_their_getter_but_every_constraint() {
    assertSchema(
        constrained.forReading(Conflicting.class).path("properties"),
        """
        {
          "code": {
            "type": "string", "minLength": 2, "maxLength": 3, "pattern": "^a", "format": "one",
            "enum": ["abc"]
          },
          "count": {"type": "integer", "minimum": 1, "maximum": 5},
          "nick": {"type": ["string", "null"], "maxLength": 3, "description": "Nick"},
          "sizes": {
            "type": "object", "additionalProperties": {"type": "integer"},
            "maxProperties": 2, "description": "Set"
          },
          "tags": {"type": "array", "items": {"type": "string"}, "minItems": 1, "maxItems": 2}
        }
        """);
  }

  public static class Sharing extends Holder {
    public void setSizes(Map<String, Integer> sizes) {
      this.held = sizes;
    }

    @Size(max = 2)
    public Map<String, Integer> getSizes() {
      return Map.of();
    }

    public void setCounts(Map<String, Integer> counts) {
      this.held = counts;
    }

    public void setTotals(Map<String, Integer> totals) {
      this.held = totals;
    }
  }

  @Test
  void have_their_getters_keywords_apart_from_a_definition_they_share() {
    assertSchema(
        constrained.forReading(Sharing.class).path("properties"),
        """
        {
          "sizes": {
            "type": "object", "additionalProperties": {"type": "integer"}, "maxProperties": 2
          },
          "counts": {"$ref": "#/$defs/Map(String,Integer)"},
          "totals": {"$ref": "#/$defs/Map(String,Integer)"}
        }
        """);
  }

  /** Says so in the schema of what it is given last, once every library has written. */
  private static final class Completing implements AnnotationLibrary {

    @Override
    public void register(SchemaGeneratorConfigBuilder config) {
      // Nothing for the generator.
    }

    @Override
    public void apply(AnnotatedElement element, ObjectNode schema, ObjectMapper mapper) {
      schema.put("applied", !schema.has("description"));
    }

    @Override
    public void complete(AnnotatedElement element, ObjectNode schema) {
      schema.put("completed", schema.has("description"));
    }
  }

  public static class Tool {
    public void call(@Schema(description = "Who") String name) {
      // Only its parameter matters.
    }
  }

  @Test
  void are_completed_once_every_library_has_written_as_parameters_are() throws Exception {
    JsonSchemas completing =
        JsonSchemas.builder(mapper)
            .annotations(new Completing())
            .annotations(new OpenApiAnnotations())
            .build();
    ObjectNode schema = mapper.createObjectNode();

    new AnnotationLibraries(List.of(new Completing(), new OpenApiAnnotations()), mapper)
        .describe(Tool.class.getMethod("call", String.class).getParameters()[0], schema);

    assertSchema(schema, "{\"applied\": true, \"description\": \"Who\", \"completed\": true}");
    assertThat(completing.forReading(Documented.class).at("/properties/name/completed").asBoolean())
        .isTrue();
  }

  public static class Disagreeing {
    @Schema(description = "Field")
    private String name;

    @Schema(description = "Getter")
    public String getName() {
      return name;
    }

    public void setName(String name) {
      this.name = name;
    }
  }

  @Test
  void differ_from_one_with_a_field_which_is_documented_by_that_first() {
    assertThat(
            constrained.forReading(Disagreeing.class).at("/properties/name/description").asString())
        .isEqualTo("Field");
  }

  public static class Refused extends Holder {
    public void setDay(@Past LocalDate day) {
      this.held = day;
    }
  }

  @Test
  void are_refused_a_constraint_a_schema_cannot_express() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> constrained.forReading(Refused.class))
        .withMessageStartingWith(
            "Cannot describe property 'day' of " + Refused.class.getName() + ": @Past has no");
  }
}
