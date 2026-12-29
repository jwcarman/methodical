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
package org.jwcarman.methodical.jackson2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.jwcarman.methodical.ParameterInfo;
import org.jwcarman.methodical.ParameterResolutionException;
import org.jwcarman.methodical.ParameterResolver;
import org.jwcarman.specular.TypeRef;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class Jackson2ParameterResolverTest {

  private ObjectMapper mapper;
  private Jackson2ParameterResolver resolver;

  @BeforeEach
  void setUp() {
    mapper = new ObjectMapper();
    resolver = new Jackson2ParameterResolver(mapper);
  }

  @Test
  void shouldResolveFromObjectParamsByName() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    JsonNode params = mapper.readTree("{\"name\": \"Alice\"}");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isEqualTo("Alice");
  }

  @Test
  void shouldResolveFromArrayParamsByPosition() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    JsonNode params = mapper.readTree("[\"Alice\"]");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isEqualTo("Alice");
  }

  static Stream<Arguments> nullCases() throws Exception {
    ObjectMapper m = new ObjectMapper();
    return Stream.of(
        Arguments.of("null params", null, "name", 0),
        Arguments.of("missing key", m.readTree("{\"other\": \"value\"}"), "name", 0),
        Arguments.of("array out of bounds", m.readTree("[\"Alice\"]"), "name", 5),
        Arguments.of("JsonNull params", m.readTree("null"), "name", 0));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("nullCases")
  void shouldReturnNullWhenExpected(
      String description, JsonNode params, String paramName, int index) throws Exception {
    ParameterInfo info = paramInfo(paramName, index, String.class);
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isNull();
  }

  @Test
  void shouldDeserializeComplexTypes() throws Exception {
    ParameterInfo info = paramInfo("value", 0, int.class);
    JsonNode params = mapper.readTree("{\"value\": 42}");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isEqualTo(42);
  }

  @Test
  void shouldReturnSentNullForExplicitJsonNullEvenForPrimitiveParameter() throws Exception {
    // Without the isNull() check, Jackson would coerce null to 0 for an int parameter.
    ParameterInfo info = paramInfo("value", 0, int.class);
    JsonNode params = mapper.readTree("{\"value\": null}");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isSameAs(ParameterResolver.Binding.NULL);
  }

  @Test
  void shouldAlwaysBindSuccessfully() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    assertThat(resolver.bind(info)).isPresent();
  }

  @Test
  void shouldReturnNullForScalarParams() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    JsonNode params = mapper.readTree("\"just a string\"");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isNull();
  }

  @Test
  void shouldThrowInvalidOnDeserializationError() throws Exception {
    ParameterInfo info = paramInfo("value", 0, int.class);
    JsonNode params = mapper.readTree("{\"value\": \"not a number\"}");
    var binding = resolver.bind(info).orElseThrow();
    assertThatThrownBy(() -> binding.resolve(params))
        .isInstanceOf(ParameterResolutionException.class)
        .hasMessage("Invalid value for argument: expected integer")
        .extracting(e -> ((ParameterResolutionException) e).reason())
        .isEqualTo(ParameterResolutionException.Reason.INVALID);
  }

  @Test
  void shouldNameNoExpectationWhenTheValueHasTheExpectedJsonType() throws Exception {
    ParameterInfo info = paramInfo("value", 0, int.class);
    JsonNode params = mapper.readTree("{\"value\": 99999999999}");
    var binding = resolver.bind(info).orElseThrow();
    assertThatThrownBy(() -> binding.resolve(params))
        .isInstanceOf(ParameterResolutionException.class)
        .hasMessage("Invalid value for argument")
        .hasCauseInstanceOf(java.io.IOException.class);
  }

  @Test
  void shouldReturnSentNullForAValueThatReadsAsNull() throws Exception {
    ParameterInfo info = paramInfo("value", 0, Integer.class);
    JsonNode params = mapper.readTree("{\"value\": \"\"}");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isSameAs(ParameterResolver.Binding.NULL);
  }

  private ParameterInfo paramInfo(String paramName, int index, Class<?> type) throws Exception {
    Method method = TestTarget.class.getMethod("method", String.class, int.class);
    Parameter param = method.getParameters()[paramName.equals("name") ? 0 : 1];
    return ParameterInfo.of(param, index, TypeRef.of(type));
  }

  public static class TestTarget {
    public void method(String name, int value) {
      // no-op
    }
  }

  @Nested
  class When_parameter_type_is_generic {

    @Test
    void binds_list_elements_to_the_declared_element_type() throws Exception {
      Parameter param = GenericTarget.class.getMethod("items", List.class).getParameters()[0];
      ParameterInfo info = ParameterInfo.of(param, 0, TypeRef.parameterType(param));
      JsonNode params = mapper.readTree("{\"items\": [{\"name\": \"a\"}]}");
      Object result = resolver.bind(info).orElseThrow().resolve(params);
      assertThat(result).asInstanceOf(LIST).containsExactly(new Item("a"));
    }

    @Test
    void binds_type_variables_resolved_against_the_target_class() throws Exception {
      Parameter param = ItemConsumer.class.getMethod("accept", List.class).getParameters()[0];
      ParameterInfo info =
          ParameterInfo.of(param, 0, TypeRef.parameterType(param, ItemConsumer.class));
      JsonNode params = mapper.readTree("{\"items\": [{\"name\": \"a\"}]}");
      Object result = resolver.bind(info).orElseThrow().resolve(params);
      assertThat(result).asInstanceOf(LIST).containsExactly(new Item("a"));
    }
  }

  public record Item(String name) {}

  public static class GenericTarget {
    public void items(List<Item> items) {
      // no-op
    }
  }

  public abstract static class Consumer<T> {
    public void accept(List<T> items) {
      // no-op
    }
  }

  public static class ItemConsumer extends Consumer<Item> {}
}
