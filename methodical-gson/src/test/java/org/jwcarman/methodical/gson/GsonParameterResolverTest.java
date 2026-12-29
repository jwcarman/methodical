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
package org.jwcarman.methodical.gson;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonParser;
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
import org.jwcarman.methodical.ParameterResolver;
import org.jwcarman.specular.TypeRef;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GsonParameterResolverTest {

  private Gson gson;
  private GsonParameterResolver resolver;

  @BeforeEach
  void setUp() {
    gson = new Gson();
    resolver = new GsonParameterResolver(gson);
  }

  @Test
  void shouldResolveFromObjectParamsByName() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    JsonElement params = JsonParser.parseString("{\"name\": \"Alice\"}");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isEqualTo("Alice");
  }

  @Test
  void shouldResolveFromArrayParamsByPosition() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    JsonElement params = JsonParser.parseString("[\"Alice\"]");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isEqualTo("Alice");
  }

  static Stream<Arguments> nullCases() throws Exception {
    return Stream.of(
        Arguments.of("null params", null, "name", 0),
        Arguments.of("missing key", JsonParser.parseString("{\"other\": \"value\"}"), "name", 0),
        Arguments.of("array out of bounds", JsonParser.parseString("[\"Alice\"]"), "name", 5),
        Arguments.of("array index equal to size", JsonParser.parseString("[\"Alice\"]"), "name", 1),
        Arguments.of("JsonNull params", JsonNull.INSTANCE, "name", 0));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("nullCases")
  void shouldReturnNullWhenExpected(
      String description, JsonElement params, String paramName, int index) throws Exception {
    ParameterInfo info = paramInfo(paramName, index, String.class);
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isNull();
  }

  @Test
  void shouldDeserializeComplexTypes() throws Exception {
    ParameterInfo info = paramInfo("value", 0, int.class);
    JsonElement params = JsonParser.parseString("{\"value\": 42}");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isEqualTo(42);
  }

  @Test
  void shouldAlwaysReturnTrueForSupports() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    assertThat(resolver.bind(info)).isPresent();
  }

  @Test
  void shouldThrowParameterResolutionExceptionOnDeserializationError() throws Exception {
    ParameterInfo info = paramInfo("value", 0, int.class);
    JsonElement params = JsonParser.parseString("{\"value\": \"not a number\"}");
    assertThatThrownBy(() -> resolver.bind(info).orElseThrow().resolve(params))
        .isInstanceOf(org.jwcarman.methodical.ParameterResolutionException.class)
        .hasMessage("Invalid value for argument")
        .hasCauseInstanceOf(com.google.gson.JsonSyntaxException.class);
  }

  @Test
  void shouldReturnNullForScalarParams() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    JsonElement params = JsonParser.parseString("\"just a string\"");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isNull();
  }

  @Test
  void shouldReturnSentNullForJsonNull() throws Exception {
    ParameterInfo info = paramInfo("name", 0, String.class);
    JsonElement params = JsonParser.parseString("{\"name\": null}");
    Object result = resolver.bind(info).orElseThrow().resolve(params);
    assertThat(result).isSameAs(ParameterResolver.Binding.NULL);
  }

  @Test
  void shouldReturnSentNullForAValueThatReadsAsNull() throws Exception {
    Gson blankAsNull =
        new GsonBuilder()
            .registerTypeAdapter(
                String.class,
                (JsonDeserializer<String>)
                    (json, type, context) ->
                        json.getAsString().isEmpty() ? null : json.getAsString())
            .create();
    ParameterInfo info = paramInfo("name", 0, String.class);
    JsonElement params = JsonParser.parseString("{\"name\": \"\"}");
    Object result = new GsonParameterResolver(blankAsNull).bind(info).orElseThrow().resolve(params);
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
      JsonElement params = JsonParser.parseString("{\"items\": [{\"name\": \"a\"}]}");
      Object result = resolver.bind(info).orElseThrow().resolve(params);
      assertThat(result).asInstanceOf(LIST).containsExactly(new Item("a"));
    }

    @Test
    void binds_type_variables_resolved_against_the_target_class() throws Exception {
      Parameter param = ItemConsumer.class.getMethod("accept", List.class).getParameters()[0];
      ParameterInfo info =
          ParameterInfo.of(param, 0, TypeRef.parameterType(param, ItemConsumer.class));
      JsonElement params = JsonParser.parseString("{\"items\": [{\"name\": \"a\"}]}");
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
