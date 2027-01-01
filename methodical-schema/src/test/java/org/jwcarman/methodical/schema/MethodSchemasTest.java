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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.victools.jsonschema.generator.Option;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.BoundParameter;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.Named;
import org.jwcarman.methodical.ParameterResolutionException;
import org.jwcarman.methodical.ParameterResolver;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MethodSchemasTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
  private final JsonSchemas types =
      JsonSchemas.builder(mapper)
          .annotations(new JakartaValidationAnnotations())
          .annotations(new OpenApiAnnotations())
          .build();
  private final MethodSchemas schemas = MethodSchemas.create(types);

  /** Claims only the parameter named {@code requestId}. */
  private final ParameterResolver<JsonNode> requestIds =
      info -> info.name().equals("requestId") ? Optional.of(argument -> "req-1") : Optional.empty();

  static Method method(Class<?> type, String name) {
    for (Method m : type.getMethods()) {
      if (m.getName().equals(name)) {
        return m;
      }
    }
    throw new IllegalArgumentException(name);
  }

  private MethodInvoker<JsonNode> invoker(Object target, String name) {
    return MethodInvoker.builder(method(target.getClass(), name), target, JsonNode.class)
        .resolver(requestIds)
        .resolver(json)
        .requireValues()
        .build();
  }

  private void assertSchema(JsonNode actual, String expected) {
    assertThat(mapper.readTree(actual.toString())).isEqualTo(mapper.readTree(expected));
  }

  // Not int: whether a mapper refuses an object without one depends on Jackson's version.
  public record Point(Integer x, Integer y) {}

  public record Named2(String firstName, String lastName) {}

  public static class Service {
    public String none() {
      return "";
    }

    public String optional(Optional<String> text, OptionalInt i, OptionalLong l, OptionalDouble d) {
      return "";
    }

    public String raw(Optional<?> anything) {
      return "";
    }

    public String renamed(@Named("q") String query) {
      return query;
    }

    public String route(Point from, Point to) {
      return "";
    }

    public String person(Named2 person) {
      return "";
    }

    public Void nothing() {
      return null;
    }

    public List<Point> points() {
      return List.of();
    }

    public Wrapper<Point> wrapped() {
      return new Wrapper<>(new Point(0, 0));
    }

    public String text() {
      return "";
    }
  }

  /** A library's own result wrapper, which a return type mapper unwraps. */
  public record Wrapper<T>(T value) {}

  /** A generic base whose type variable the target binds. */
  public abstract static class Repository<T> {
    public T find(String id) {
      return null;
    }
  }

  public static class PointRepository extends Repository<Point> {}

  @Nested
  class Parameters {

    @Test
    void describes_the_parameters_the_json_resolver_binds() {
      MethodInvoker<JsonNode> invoker = invoker(new WeatherService(), "forecast");

      assertSchema(
          schemas.parameters(invoker, json),
          """
          {
            "type": "object",
            "properties": {
              "location": {
                "type": "object",
                "description": "Where to forecast",
                "properties": {
                  "city": {
                    "type": "string",
                    "description": "City name",
                    "minLength": 1,
                    "pattern": "^[\\\\s\\\\S]*[^\\\\t-\\\\r\\\\x1c-\\\\x20\\\\u1680\\\\u2000-\\\\u2006\\\\u2008-\\\\u200a\\\\u2028\\\\u2029\\\\u205f\\\\u3000][\\\\s\\\\S]*$"
                  },
                  "country": {
                    "type": "string",
                    "description": "ISO 3166 country code",
                    "pattern": "^[A-Z]{2}$"
                  }
                },
                "required": ["city"]
              },
              "days": {
                "type": "integer",
                "description": "How many days ahead",
                "minimum": 1,
                "maximum": 14
              },
              "units": {
                "description": "Units to report in",
                "anyOf": [
                  {"type": "string", "enum": ["METRIC", "IMPERIAL"]},
                  {"type": "null"}
                ]
              },
              "note": {"type": ["string", "null"], "maxLength": 200}
            },
            "required": ["location", "days"]
          }
          """);
    }

    @Test
    void annotations_add_nothing_unless_their_library_is_registered() {
      MethodInvoker<JsonNode> invoker = invoker(new WeatherService(), "forecast");

      ObjectNode plain = MethodSchemas.create(JsonSchemas.create(mapper)).parameters(invoker, json);

      assertSchema(
          plain.at("/properties/days"),
          """
          {"type": "integer"}
          """);
      assertSchema(
          plain.at("/properties/location"),
          """
          {
            "type": "object",
            "properties": {"city": {"type": "string"}, "country": {"type": "string"}}
          }
          """);
    }

    @Test
    void the_schema_agrees_with_what_the_invoker_enforces() {
      MethodInvoker<JsonNode> invoker = invoker(new WeatherService(), "forecast");

      Object result =
          invoker.invoke(mapper.readTree("{\"location\":{\"city\":\"Paris\"},\"days\":3}"));
      assertThat(result).isInstanceOf(WeatherService.Forecast.class);

      JsonNode missingLocation = mapper.readTree("{\"days\":3}");
      assertThatThrownBy(() -> invoker.invoke(missingLocation))
          .isInstanceOf(ParameterResolutionException.class)
          .hasMessage("No value for argument 'location'");
    }

    @Test
    void another_resolvers_parameters_are_described_by_that_resolver() {
      MethodInvoker<JsonNode> invoker = invoker(new WeatherService(), "forecast");

      assertSchema(
          schemas.parameters(invoker, requestIds),
          """
          {"type": "object", "properties": {"requestId": {"type": "string"}}, "required": ["requestId"]}
          """);
    }

    @Test
    void a_method_without_parameters_has_no_properties() {
      assertSchema(
          schemas.parameters(invoker(new Service(), "none"), json),
          """
          {"type": "object", "properties": {}}
          """);
    }

    @Test
    void optionals_are_described_as_the_value_inside_and_admit_null() {
      assertSchema(
          schemas.parameters(invoker(new Service(), "optional"), json),
          """
          {
            "type": "object",
            "properties": {
              "text": {"type": ["string", "null"]},
              "i": {"type": ["integer", "null"]},
              "l": {
                "type": ["integer", "null"],
                "exclusiveMaximum": 9223372036854775808
              },
              "d": {"type": ["number", "null"]}
            }
          }
          """);
    }

    @Test
    void a_wildcard_optional_is_any_value() {
      assertSchema(
          schemas.parameters(invoker(new Service(), "raw"), json),
          """
          {"type": "object", "properties": {"anything": {}}}
          """);
    }

    @Test
    void uses_the_name_the_invoker_resolves_by() {
      MethodInvoker<JsonNode> invoker =
          MethodInvoker.builder(method(Service.class, "renamed"), new Service(), JsonNode.class)
              .nameResolver(p -> Optional.of("search." + p.getAnnotation(Named.class).value()))
              .resolver(json)
              .build();

      assertSchema(
          schemas.parameters(invoker, json),
          """
          {"type": "object", "properties": {"search.q": {"type": "string"}}}
          """);
    }

    @Test
    void a_type_used_twice_is_described_once_under_defs() {
      assertSchema(
          schemas.parameters(invoker(new Service(), "route"), json),
          """
          {
            "type": "object",
            "properties": {
              "from": {"$ref": "#/$defs/Point"},
              "to": {"$ref": "#/$defs/Point"}
            },
            "required": ["from", "to"],
            "$defs": {
              "Point": {
                "type": "object",
                "properties": {"x": {"type": "integer"}, "y": {"type": "integer"}}
              }
            }
          }
          """);
    }

    @Test
    void member_names_follow_the_mappers_naming_strategy() {
      ObjectMapper snake =
          JsonMapper.builder().propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();
      Jackson3ParameterResolver snakeJson = new Jackson3ParameterResolver(snake);
      MethodInvoker<JsonNode> invoker =
          MethodInvoker.builder(method(Service.class, "person"), new Service(), JsonNode.class)
              .resolver(snakeJson)
              .build();

      ObjectNode schema =
          MethodSchemas.create(JsonSchemas.create(snake)).parameters(invoker, snakeJson);

      assertThat(schema.at("/properties/person/properties").propertyNames())
          .containsExactlyInAnyOrder("first_name", "last_name");
      Object bound =
          invoker.invoke(
              snake.readTree("{\"person\":{\"first_name\":\"Ada\",\"last_name\":\"L\"}}"));
      assertThat(bound).isEqualTo("");
    }

    @Test
    void the_generator_settings_can_be_adjusted() {
      JsonSchemas strict =
          JsonSchemas.builder(mapper)
              .configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
              .build();

      ObjectNode schema =
          MethodSchemas.create(strict).parameters(invoker(new Service(), "person"), json);

      assertThat(schema.at("/properties/person/additionalProperties").asBoolean(true)).isFalse();
    }

    @Test
    void parameters_are_as_closed_to_other_names_as_the_types_described() {
      JsonSchemas closed =
          JsonSchemas.builder(mapper)
              .configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
              .build();
      MethodInvoker<JsonNode> invoker = invoker(new Service(), "person");

      assertThat(
              MethodSchemas.create(closed).parameters(invoker, json).path("additionalProperties"))
          .isEqualTo(mapper.getNodeFactory().booleanNode(false));
      assertThat(MethodSchemas.create(mapper).parameters(invoker, json).has("additionalProperties"))
          .isFalse();
    }

    record Adjusted(String name) {}

    @Test
    void every_adjustment_of_the_generator_settings_counts_the_last_one_most() {
      JsonSchemas adjusted =
          JsonSchemas.builder(mapper)
              .configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
              .configure(config -> config.forTypesInGeneral().withTitleResolver(_ -> "Kept"))
              .build();
      JsonSchemas undone =
          JsonSchemas.builder(mapper)
              .configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
              .configure(
                  config -> config.without(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
              .build();

      JsonNode schema = adjusted.forReading(Adjusted.class);

      assertThat(schema.path("additionalProperties").asBoolean(true)).isFalse();
      assertThat(schema.path("title").asString()).isEqualTo("Kept");
      assertThat(undone.forReading(Adjusted.class).has("additionalProperties")).isFalse();
    }

    @Test
    void requires_an_invoker_and_a_resolver() {
      MethodInvoker<JsonNode> invoker = invoker(new Service(), "none");
      assertThatThrownBy(() -> schemas.parameters((MethodInvoker<?>) null, json))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("invoker");
      assertThatThrownBy(() -> schemas.parameters(invoker, null))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("boundBy");
      assertThatThrownBy(() -> schemas.parameters((List<BoundParameter>) null, json))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("parameters");
    }

    @Test
    void describes_the_bound_parameters_an_invocation_reports() {
      MethodInvoker<JsonNode> invoker = invoker(new Service(), "person");

      assertThat(schemas.parameters(invoker.parameters(), json))
          .isEqualTo(schemas.parameters(invoker, json));
    }

    @Test
    void a_bare_invoker_cannot_be_described() {
      MethodInvoker<JsonNode> lambda = argument -> argument;
      assertThatThrownBy(() -> schemas.parameters(lambda, json))
          .isInstanceOf(UnsupportedOperationException.class);
    }
  }

  @Nested
  class Returns {

    @Test
    void describes_the_return_type() {
      assertSchema(
          schemas.returns(invoker(new Service(), "points")).orElseThrow(),
          """
          {
            "type": "array",
            "items": {
              "type": "object",
              "properties": {"x": {"type": "integer"}, "y": {"type": "integer"}}
            }
          }
          """);
    }

    @Test
    void void_and_Void_have_none() {
      assertThat(schemas.returns(invoker(new WeatherService(), "reset"))).isEmpty();
      assertThat(schemas.returns(invoker(new Service(), "nothing"))).isEmpty();
    }

    @Test
    void resolves_the_return_type_against_the_target() {
      MethodInvoker<JsonNode> invoker = invoker(new PointRepository(), "find");

      assertThat(schemas.returns(invoker).orElseThrow().at("/properties").propertyNames())
          .containsExactlyInAnyOrder("x", "y");
    }

    @Test
    void a_mapper_picks_the_type_to_describe() {
      MethodSchemas unwrapping =
          MethodSchemas.builder(JsonSchemas.create(mapper))
              .returnType(type ->
                  type.erasure() == Wrapper.class
                      ? type.typeArgument(Wrapper.class, 0).orElse(TypeRef.of(void.class))
                      : type)
              .build();

      assertThat(
              unwrapping
                  .returns(invoker(new Service(), "wrapped"))
                  .orElseThrow()
                  .at("/properties")
                  .propertyNames())
          .containsExactlyInAnyOrder("x", "y");
      assertThat(
              unwrapping
                  .returns(invoker(new Service(), "text"))
                  .orElseThrow()
                  .get("type")
                  .asString())
          .isEqualTo("string");
    }

    @Test
    void a_mapper_returns_void_to_describe_nothing() {
      MethodSchemas textless =
          MethodSchemas.builder(JsonSchemas.create(mapper))
              .returnType(type -> type.erasure() == String.class ? TypeRef.of(void.class) : type)
              .build();

      assertThat(textless.returns(invoker(new Service(), "text"))).isEmpty();
    }

    @Test
    void a_mapper_must_return_a_type() {
      MethodSchemas broken =
          MethodSchemas.builder(JsonSchemas.create(mapper)).returnType(type -> null).build();
      MethodInvoker<JsonNode> invoker = invoker(new Service(), "text");

      assertThatThrownBy(() -> broken.returns(invoker))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("the return type mapper returned null");
    }

    @Test
    void requires_an_invoker() {
      assertThatThrownBy(() -> schemas.returns(null))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("invoker");
    }
  }

  @Nested
  class Types {

    @Test
    void describes_a_type_as_a_standalone_document() {
      assertSchema(
          types.forReading(new TypeRef<Map<String, Point>>() {}),
          """
          {
            "type": "object",
            "additionalProperties": {
              "type": "object",
              "properties": {"x": {"type": "integer"}, "y": {"type": "integer"}}
            }
          }
          """);
    }

    @Test
    void shared_types_go_under_defs() {
      ObjectNode schema = types.forReading(Pair.class);

      assertThat(schema.at("/$defs/Point/properties").propertyNames())
          .containsExactlyInAnyOrder("x", "y");
    }

    @Test
    void requires_a_type() {
      assertThatThrownBy(() -> types.forReading((TypeRef<?>) null))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("type");
    }
  }

  public record Pair(Point left, Point right) {}

  @Test
  void keeps_the_mapper_it_was_built_with() {
    JsonMapper own = JsonMapper.builder().build();

    assertThat(JsonSchemas.create(own).mapper()).isSameAs(own);
  }

  @Test
  void the_builder_rejects_nulls() {
    assertThatThrownBy(() -> JsonSchemas.create(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("mapper");
    JsonSchemas nothing = null;
    assertThatThrownBy(() -> MethodSchemas.create(nothing))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("schemas");
    MethodSchemas.Builder methods = MethodSchemas.builder(types);
    assertThatThrownBy(() -> methods.returnType(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("returnType");
    JsonSchemas.Builder builder = JsonSchemas.builder(mapper);
    assertThatThrownBy(() -> builder.configure(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("customizer");
    assertThatThrownBy(() -> builder.annotations(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("library");
  }
}
