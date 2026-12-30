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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonIncludeProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Fields are described as the mapper reads them: by its names, without what it drops. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PropertyNamesTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final MethodSchemas schemas = MethodSchemas.create(mapper);

  private JsonNode schemaOf(Class<?> type) {
    return schemas.schemaOf(TypeRef.of(type));
  }

  private Set<String> properties(Class<?> type) {
    Set<String> names = new TreeSet<>();
    schemaOf(type).path("properties").propertyNames().forEach(names::add);
    return names;
  }

  /** Read as {@code read_x}, written as {@code write_x}. */
  public static class Split {
    private int x;

    @JsonProperty("read_x")
    public void setX(int x) {
      this.x = x;
    }

    @JsonProperty("write_x")
    public int getX() {
      return x;
    }
  }

  @JsonIncludeProperties("kept")
  public record Included(String kept, String dropped) {}

  @JsonIgnoreProperties("dropped")
  public record Ignored(String kept, String dropped) {}

  public record Plain(String first, String second) {}

  public record Note(@Nullable String text, @Nullable List<String> tags, String title) {}

  @Test
  void a_property_is_named_as_the_mapper_reads_it() {
    assertThat(properties(Split.class)).containsExactly("read_x");
  }

  @Test
  void a_property_outside_the_inclusion_list_is_left_out() {
    assertThat(properties(Included.class)).containsExactly("kept");
  }

  @JsonIncludeProperties("first")
  interface FirstOnly {}

  @JsonIgnoreProperties("first")
  interface NotFirst {}

  @Test
  void an_inclusion_list_from_a_mixin_applies() {
    MethodSchemas mixed =
        MethodSchemas.create(JsonMapper.builder().addMixIn(Plain.class, FirstOnly.class).build());
    Set<String> names = new TreeSet<>();
    mixed.schemaOf(TypeRef.of(Plain.class)).path("properties").propertyNames().forEach(names::add);
    assertThat(names).containsExactly("first");
  }

  @Test
  void an_ignoral_from_a_mixin_applies() {
    MethodSchemas mixed =
        MethodSchemas.create(JsonMapper.builder().addMixIn(Plain.class, NotFirst.class).build());
    Set<String> names = new TreeSet<>();
    mixed.schemaOf(TypeRef.of(Plain.class)).path("properties").propertyNames().forEach(names::add);
    assertThat(names).containsExactly("second");
  }

  @Test
  void an_ignoral_from_a_config_override_applies() {
    MethodSchemas overridden =
        MethodSchemas.create(
            JsonMapper.builder()
                .withConfigOverride(
                    Plain.class,
                    o -> o.setIgnorals(JsonIgnoreProperties.Value.forIgnoredProperties("first")))
                .build());
    Set<String> names = new TreeSet<>();
    overridden
        .schemaOf(TypeRef.of(Plain.class))
        .path("properties")
        .propertyNames()
        .forEach(names::add);
    assertThat(names).containsExactly("second");
  }

  @Test
  void an_ignored_property_is_left_out() {
    assertThat(properties(Ignored.class)).containsExactly("kept");
  }

  @Test
  void every_property_is_kept_without_ignorals() {
    assertThat(properties(Plain.class)).containsExactly("first", "second");
  }

  @Test
  void a_nullable_field_admits_null_but_its_items_do_not() {
    JsonNode properties = schemaOf(Note.class).path("properties");
    assertThat(properties.path("text").path("type").toString()).isEqualTo("[\"string\",\"null\"]");
    assertThat(properties.path("tags").path("type").toString()).isEqualTo("[\"array\",\"null\"]");
    assertThat(properties.path("tags").path("items").path("type").asString()).isEqualTo("string");
    assertThat(properties.path("title").path("type").asString()).isEqualTo("string");
  }

  /** Without it, describing any type fails in a native image. */
  @Test
  void the_record_the_mapper_is_asked_to_read_is_registered_for_native_images() throws Exception {
    String metadata =
        "/META-INF/native-image/org.jwcarman.methodical/methodical-schema/reachability-metadata.json";
    try (InputStream json = PropertyNames.class.getResourceAsStream(metadata)) {
      JsonNode registered = mapper.readTree(json).at("/reflection/0");

      Class<?> type = Class.forName(registered.path("type").asString());
      assertThat(type.getNestHost()).isEqualTo(PropertyNames.class);
      assertThat(type.isRecord()).isTrue();
      assertThat(registered.path("allDeclaredConstructors").asBoolean()).isTrue();
      assertThat(registered.path("allDeclaredMethods").asBoolean()).isTrue();
    }
  }
}
