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

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Jackson's own descriptions, which need no annotation library, wherever a property is declared.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class JacksonDescriptionsTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
  private final JsonSchemas plain = JsonSchemas.create(mapper);
  private final JsonSchemas openApi =
      JsonSchemas.builder(mapper).annotations(new OpenApiAnnotations()).build();

  @JacksonAnnotationsInside
  @JsonPropertyDescription("A city")
  @Retention(RetentionPolicy.RUNTIME)
  @Target({ElementType.FIELD, ElementType.PARAMETER})
  public @interface City {}

  @JsonClassDescription("A place")
  public record Place(String name) {}

  public record Fields(
      @JsonPropertyDescription("Text") String text,
      @City String city,
      @JsonPropertyDescription("Maybe") Optional<String> maybe,
      @JsonPropertyDescription("Jackson") @Schema(description = "OpenAPI") String both,
      @JsonPropertyDescription("Jackson") @Schema(title = "Title") String titled,
      @JsonPropertyDescription("") String empty,
      String none) {}

  public static class Tool {
    public void fields(
        @JsonPropertyDescription("Text") String text,
        @City String city,
        @JsonPropertyDescription("Maybe") Optional<String> maybe,
        @JsonPropertyDescription("Jackson") @Schema(description = "OpenAPI") String both,
        @JsonPropertyDescription("Jackson") @Schema(title = "Title") String titled,
        @JsonPropertyDescription("") String empty,
        String none) {
      // Only its parameters matter.
    }

    public void once(@JsonPropertyDescription("Where to") Place to) {
      // Only its parameters matter.
    }

    public void twice(@JsonPropertyDescription("Where from") Place from, Place to) {
      // Only its parameters matter.
    }

    public void parameter(
        @JsonPropertyDescription("Jackson") @Parameter(description = "OpenAPI") String both,
        @JsonPropertyDescription("Jackson") @Parameter String undescribed,
        @Schema(description = "Schema") @Parameter(description = "Parameter") String schema,
        @Schema(title = "Title") @Parameter(description = "Parameter") String titled,
        @Parameter(description = "Where to") Place place) {
      // Only its parameters matter.
    }
  }

  public static class Fieldless {
    @JsonCreator
    public Fieldless(@JsonProperty("made") @JsonPropertyDescription("Made") String made) {
      // Nothing is kept: only what it reads matters.
    }

    public void setSet(@JsonPropertyDescription("Set") String set) {
      // As above.
    }
  }

  private ObjectNode parameters(JsonSchemas schemas, String method) {
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(
                MethodSchemasTest.method(Tool.class, method), new Tool(), JsonNode.class)
            .resolver(json)
            .build();
    return MethodSchemas.create(schemas).parameters(invoker, json);
  }

  private static String description(ObjectNode schema, String property) {
    return schema.at("/properties/" + property + "/description").asString(null);
  }

  @Test
  void one_on_a_parameter_needs_no_library() {
    ObjectNode schema = parameters(plain, "fields");

    assertThat(description(schema, "text")).isEqualTo("Text");
    assertThat(description(schema, "city")).isEqualTo("A city");
    assertThat(description(schema, "none")).isNull();
  }

  @Test
  void a_parameter_is_described_as_a_field_with_the_same_annotations() {
    for (JsonSchemas schemas : new JsonSchemas[] {plain, openApi}) {
      JsonNode fields = schemas.forReading(TypeRef.of(Fields.class)).get("properties");

      assertThat(parameters(schemas, "fields").get("properties")).isEqualTo(fields);
    }
  }

  @Test
  void one_from_openapi_wins() {
    assertThat(description(parameters(openApi, "fields"), "both")).isEqualTo("OpenAPI");
    assertThat(description(parameters(openApi, "fields"), "titled")).isEqualTo("Jackson");
  }

  @Test
  void one_from_openapis_parameter_wins_over_all_but_its_schemas() {
    ObjectNode schema = parameters(openApi, "parameter");

    assertThat(description(schema, "both")).isEqualTo("OpenAPI");
    assertThat(description(schema, "undescribed")).isEqualTo("Jackson");
    assertThat(description(schema, "schema")).isEqualTo("Schema");
    assertThat(description(schema, "titled")).isEqualTo("Parameter");
    assertThat(description(schema, "place")).isEqualTo("Where to");
  }

  @Test
  void one_on_a_parameter_wins_over_its_types() {
    assertThat(description(parameters(plain, "once"), "to")).isEqualTo("Where to");
  }

  @Test
  void one_on_a_parameter_of_a_shared_type_is_its_own() {
    ObjectNode schema = parameters(plain, "twice");

    assertThat(description(schema, "from")).isEqualTo("Where from");
    assertThat(schema.at("/$defs/Place/description").asString()).isEqualTo("A place");
    assertThat(schema.at("/properties/to").has("description")).isFalse();
  }

  @Test
  void one_on_a_setters_or_a_creators_parameter_counts_without_a_field() {
    ObjectNode schema = plain.forReading(TypeRef.of(Fieldless.class));

    assertThat(description(schema, "made")).isEqualTo("Made");
    assertThat(description(schema, "set")).isEqualTo("Set");
  }
}
