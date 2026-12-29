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
package org.jwcarman.methodical.jackson3;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.jwcarman.methodical.Argument;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.Named;
import org.jwcarman.methodical.ParameterInfo;
import org.jwcarman.methodical.ParameterResolutionException;
import org.jwcarman.methodical.ParameterResolver;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class Jackson3ParameterResolverTest {

  private ObjectMapper mapper;
  private Jackson3ParameterResolver resolver;

  @BeforeEach
  void setUp() {
    mapper = new ObjectMapper();
    resolver = new Jackson3ParameterResolver(mapper);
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

  static Stream<Arguments> nullCases() {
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
  void shouldAlwaysReturnTrueForSupports() throws Exception {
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

  @Nested
  class When_invoked_through_a_method_invoker {

    private MethodInvoker<JsonNode> invoker(String name, Class<?> type) throws Exception {
      Method method = Tool.class.getMethod(name, type);
      return MethodInvoker.builder(method, new Tool(), JsonNode.class)
          .nameResolver(
              p -> Optional.ofNullable(p.getAnnotation(Named.class)).map(n -> "tool." + n.value()))
          .resolver(resolver)
          .build();
    }

    @Test
    void missing_primitive_fails_with_parameter_resolution_exception() throws Exception {
      var invoker = invoker("quantity", int.class);
      JsonNode empty = mapper.readTree("{}");
      assertThatThrownBy(() -> invoker.invoke(empty))
          .isInstanceOf(ParameterResolutionException.class)
          .hasMessage("No value for argument 'qty'");
    }

    @Test
    void json_null_primitive_fails_with_parameter_resolution_exception() throws Exception {
      var invoker = invoker("quantity", int.class);
      JsonNode nullQty = mapper.readTree("{\"qty\": null}");
      assertThatThrownBy(() -> invoker.invoke(nullQty))
          .isInstanceOf(ParameterResolutionException.class)
          .hasMessage("Argument 'qty' requires a value");
    }

    @Test
    void missing_optional_receives_optional_empty() throws Exception {
      assertThat(invoker("units", Optional.class).invoke(mapper.readTree("{}")))
          .isEqualTo("units=none");
    }

    @Test
    void name_resolver_supplies_the_lookup_key() throws Exception {
      JsonNode params = mapper.readTree("{\"tool.label\": \"hi\", \"label\": \"wrong\"}");
      assertThat(invoker("label", String.class).invoke(params)).isEqualTo("label=hi");
    }
  }

  public static class Tool {
    public String quantity(int qty) {
      return "qty=" + qty;
    }

    public String units(Optional<String> units) {
      return "units=" + units.orElse("none");
    }

    public String label(@Named("label") String label) {
      return "label=" + label;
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

  public static class RawTarget {
    public String process(@Argument JsonNode raw, String name) {
      return name + ": " + raw;
    }
  }

  @Test
  void argumentAnnotatedParameterReceivesRawNodeWhenRegisteredOnInvoker() throws Exception {
    Method method = RawTarget.class.getMethod("process", JsonNode.class, String.class);
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(method, new RawTarget(), JsonNode.class).resolver(resolver).build();
    JsonNode params = mapper.readTree("{\"name\": \"Alice\"}");
    assertThat(invoker.invoke(params)).isEqualTo("Alice: " + params);
  }
}
