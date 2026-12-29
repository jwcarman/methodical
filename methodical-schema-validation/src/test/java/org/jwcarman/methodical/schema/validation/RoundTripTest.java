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
package org.jwcarman.methodical.schema.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonIncludeProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.schema.MethodSchemas;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the mapper writes must fit the schema, and read back as the same value: a schema that
 * disagrees with binding refuses what the mapper reads, or advertises what it ignores.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RoundTripTest {

  private final ObjectMapper mapper = JsonMapper.builder().build();
  private final MethodSchemas schemas = MethodSchemas.create(mapper);

  private <T> void roundTrips(TypeRef<T> type, T value) {
    JsonNode schema = schemas.schemaOf(type);
    JsonNode written = mapper.valueToTree(value);
    assertThat(SchemaValidator.compile(schema).validate(written))
        .as("%s against %s", written, schema)
        .isEmpty();
    Object read = mapper.readValue(written.toString(), mapper.constructType(type.type()));
    assertThat(read).isEqualTo(value);
  }

  private Set<String> properties(Class<?> type) {
    Set<String> names = new java.util.TreeSet<>();
    schemas.schemaOf(TypeRef.of(type)).path("properties").propertyNames().forEach(names::add);
    return names;
  }

  public enum Shade {
    LIGHT,
    DARK;

    @Override
    public String toString() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }

  public record Note(@Nullable String text) {}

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
  public record Pick(String kept, String dropped) {}

  @Test
  void an_enum_is_described_by_the_values_the_mapper_writes() {
    roundTrips(TypeRef.of(Shade.class), Shade.LIGHT);
  }

  @Test
  void an_optional_map_value_is_the_value_or_null() {
    Map<String, Optional<Integer>> values = new LinkedHashMap<>();
    values.put("some", Optional.of(1));
    values.put("none", Optional.empty());
    roundTrips(new TypeRef<Map<String, Optional<Integer>>>() {}, values);
  }

  @Test
  void an_optional_list_item_is_the_value_or_null() {
    roundTrips(
        new TypeRef<List<Optional<String>>>() {},
        new ArrayList<>(Arrays.asList(Optional.empty(), Optional.of("a"))));
  }

  @Test
  void a_nullable_field_admits_null() {
    roundTrips(TypeRef.of(Note.class), new Note(null));
  }

  @Test
  void a_property_is_named_as_the_mapper_reads_it() {
    assertThat(properties(Split.class)).containsExactly("read_x");
  }

  @Test
  void a_property_the_mapper_drops_on_read_is_left_out() {
    assertThat(properties(Pick.class)).containsExactly("kept");
  }
}
