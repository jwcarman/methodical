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
package org.jwcarman.methodical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.specular.TypeRef;

/** Exercises {@link ParameterResolver#from(Function)}. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AdaptedResolverTest {

  /** An argument that carries a map of values among other things. */
  record Request(String caller, Map<String, Object> values) {}

  public static class Greeter {
    public String greet(String name, String caller) {
      return name + " from " + caller;
    }
  }

  /** Binds a parameter from the map by its name, when the map's key is the parameter's name. */
  private final ParameterResolver<Map<String, Object>> byName =
      info ->
          "name".equals(info.name())
              ? Optional.of(values -> values == null ? "nobody" : values.get(info.name()))
              : Optional.empty();

  private final ParameterResolver<Request> caller =
      info -> "caller".equals(info.name()) ? Optional.of(Request::caller) : Optional.empty();

  private MethodInvoker<Request> invoker(ParameterResolver<Request> values) throws Exception {
    Method greet = Greeter.class.getMethod("greet", String.class, String.class);
    return MethodInvoker.builder(greet, new Greeter(), Request.class)
        .resolver(caller)
        .resolver(values)
        .build();
  }

  @Test
  void binds_from_what_the_argument_carries() throws Exception {
    MethodInvoker<Request> invoker = invoker(byName.from(Request::values));

    assertThat(invoker.invoke(new Request("Bob", Map.of("name", "Ann")))).isEqualTo("Ann from Bob");
  }

  @Test
  void claims_only_what_the_adapted_resolver_claims() throws Exception {
    ParameterResolver.Adapted<Request, Map<String, Object>> values = byName.from(Request::values);
    MethodInvoker<Request> invoker = invoker(values);

    assertThat(invoker.parameters())
        .extracting(BoundParameter::resolver)
        .containsExactly(values, caller);
  }

  @Test
  void a_null_argument_reaches_the_adapted_resolver_as_null() throws Exception {
    Function<Request, Map<String, Object>> never =
        request -> {
          throw new AssertionError("not called for a null argument");
        };
    ParameterResolver.Adapted<Request, Map<String, Object>> values = byName.from(never);
    ParameterResolver.Binding<Request> binding = bindingOf(values);

    assertThat(binding.resolve(null)).isEqualTo("nobody");
  }

  @Test
  void keeps_the_resolver_and_the_accessor() {
    Function<Request, Map<String, Object>> accessor = Request::values;
    ParameterResolver.Adapted<Request, Map<String, Object>> values = byName.from(accessor);

    assertThat(values.resolver()).isSameAs(byName);
    assertThat(values.argument()).isSameAs(accessor);
  }

  @Test
  void requires_a_resolver_and_an_accessor() {
    assertThatThrownBy(() -> new ParameterResolver.Adapted<Request, String>(null, Request::caller))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("resolver");
    assertThatThrownBy(() -> byName.from(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("argument");
  }

  private static ParameterResolver.Binding<Request> bindingOf(ParameterResolver<Request> resolver)
      throws Exception {
    Method greet = Greeter.class.getMethod("greet", String.class, String.class);
    Parameter parameter = greet.getParameters()[0];
    ParameterInfo name =
        new ParameterInfo(parameter, 0, "name", TypeRef.parameterType(parameter, Greeter.class));
    return resolver.bind(name).orElseThrow();
  }
}
