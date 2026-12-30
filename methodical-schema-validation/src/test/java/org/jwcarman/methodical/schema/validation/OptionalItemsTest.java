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

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.jwcarman.methodical.schema.MethodSchemas;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** An {@code Optional} in a container is its value or null, and nothing else. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OptionalItemsTest {

  private static final ObjectMapper MAPPER = JsonMapper.builder().build();

  public enum Color {
    RED,
    BLUE
  }

  public record Point(int x) {}

  public record Tree(List<List<Optional<Tree>>> children) {}

  public record Colors(List<Optional<Color>> v) {}

  public record Points(List<Optional<Point>> v) {}

  /** Uses one type often enough for it to be shared. */
  public record Shared(Point first, List<Optional<Point>> v, Map<String, Optional<Point>> map) {}

  public record Numbers(List<Optional<BigDecimal>> v) {}

  public record Ints(List<OptionalInt> v) {}

  public record Arrays(Optional<BigDecimal>[] v) {}

  public record PrimitiveArrays(OptionalInt[] v) {}

  public record Lists(Optional<List<Optional<Point>>> v) {}

  static Stream<Arguments> types() {
    return Stream.of(
        Arguments.of(new TypeRef<List<Optional<Color>>>() {}, "[\"RED\", null]", "[\"GREEN\"]"),
        Arguments.of(
            new TypeRef<List<Optional<Point>>>() {}, "[{\"x\": 1}, null]", "[{\"x\": \"y\"}]"),
        Arguments.of(
            new TypeRef<Map<String, Optional<Point>>>() {},
            "{\"a\": {\"x\": 1}, \"b\": null}",
            "{\"a\": 1}"),
        Arguments.of(
            TypeRef.of(Tree.class),
            "{\"children\": [[null, {\"children\": []}]]}",
            "{\"children\": [[{\"children\": 1}]]}"),
        Arguments.of(TypeRef.of(Colors.class), "{\"v\": [\"RED\", null]}", "{\"v\": [\"GREEN\"]}"),
        Arguments.of(
            TypeRef.of(Points.class), "{\"v\": [{\"x\": 1}, null]}", "{\"v\": [{\"x\": \"y\"}]}"),
        Arguments.of(
            TypeRef.of(Shared.class),
            "{\"first\": {\"x\": 1}, \"v\": [null, {\"x\": 1}], \"map\": {\"a\": null}}",
            "{\"first\": {\"x\": 1}, \"v\": [{\"x\": \"y\"}]}"),
        Arguments.of(TypeRef.of(Numbers.class), "{\"v\": [1, null]}", "{\"v\": [\"x\"]}"),
        Arguments.of(TypeRef.of(Arrays.class), "{\"v\": [1, null]}", "{\"v\": [\"x\"]}"),
        Arguments.of(TypeRef.of(PrimitiveArrays.class), "{\"v\": [1, null]}", "{\"v\": [\"x\"]}"),
        Arguments.of(TypeRef.of(Ints.class), "{\"v\": [1, null]}", "{\"v\": [\"x\"]}"),
        Arguments.of(
            TypeRef.of(Lists.class), "{\"v\": [{\"x\": 1}, null]}", "{\"v\": [{\"x\": \"y\"}]}"));
  }

  @ParameterizedTest
  @MethodSource("types")
  void what_the_mapper_reads_passes_and_anything_else_is_refused(
      TypeRef<?> type, String valid, String invalid) {
    SchemaValidator validator =
        SchemaValidator.compile(MethodSchemas.create(MAPPER).schemaOf(type));
    JsonNode read = MAPPER.readTree(valid);

    Object bound = MAPPER.treeToValue(read, MAPPER.constructType(type.type()));

    assertThat(bound).isNotNull();
    assertThat(validator.validate(read)).isEmpty();
    assertThat(validator.validate(MAPPER.readTree(invalid))).isNotEmpty();
  }
}
