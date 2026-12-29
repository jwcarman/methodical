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

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jwcarman.specular.TypeRef;

/** What a built invoker reports about each parameter, and the opt-in required rule. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BoundParameterTest {

  /** Holds an annotation named {@code Nullable} that is none of the known ones. */
  static final class Unknown {
    private Unknown() {}

    @Retention(RetentionPolicy.RUNTIME)
    @interface Nullable {}
  }

  static class MapResolver implements ParameterResolver<Map<String, Object>> {
    @Override
    public Optional<Binding<Map<String, Object>>> bind(ParameterInfo info) {
      String name = info.name();
      return Optional.of(argument -> argument.get(name));
    }
  }

  /** Claims only parameters named {@code key}. */
  static class KeyResolver implements ParameterResolver<Map<String, Object>> {
    @Override
    public Optional<Binding<Map<String, Object>>> bind(ParameterInfo info) {
      return info.name().equals("key") ? Optional.of(argument -> "the-key") : Optional.empty();
    }
  }

  public static class Target {
    public String all(
        String text,
        int count,
        Optional<String> units,
        OptionalInt limit,
        @Nullable String typeUse,
        @jakarta.annotation.Nullable String declared,
        @Unknown.Nullable String unknown,
        @jakarta.annotation.Nullable int primitive) {
      return text;
    }

    public String text(String text) {
      return "text=" + text;
    }

    public String maybe(@Nullable String text) {
      return "text=" + text;
    }

    public String keyed(String key, String value, @Argument Map<String, Object> raw) {
      return key + "=" + value;
    }
  }

  /** A target bound through a generic base class. */
  public abstract static class Base<T> {
    public String echo(T value) {
      return String.valueOf(value);
    }
  }

  public static class IntegerTarget extends Base<Integer> {}

  private static final TypeRef<Map<String, Object>> MAP = new TypeRef<>() {};

  private static Method method(String name) {
    for (Method m : Target.class.getMethods()) {
      if (m.getName().equals(name)) {
        return m;
      }
    }
    throw new IllegalArgumentException(name);
  }

  @Nested
  class Reporting {

    @Test
    void reports_the_method_and_the_target_type() {
      Method method = method("text");
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method, new Target(), MAP).resolver(new MapResolver()).build();

      assertThat(invoker.method()).isEqualTo(method);
      assertThat(invoker.targetType()).isEqualTo(Target.class);
    }

    @Test
    void reports_names_types_and_resolvers_in_declaration_order() throws Exception {
      MapResolver values = new MapResolver();
      KeyResolver keys = new KeyResolver();
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("keyed"), new Target(), MAP)
              .resolver(keys)
              .resolver(values)
              .build();

      List<BoundParameter> parameters = invoker.parameters();

      assertThat(parameters)
          .extracting(p -> p.info().name())
          .containsExactly("key", "value", "raw");
      assertThat(parameters.get(0).boundBy(keys)).isTrue();
      assertThat(parameters.get(1).boundBy(values)).isTrue();
      assertThat(parameters.get(1).boundBy(keys)).isFalse();
      assertThat(parameters.get(2).boundBy(values)).isFalse();
      assertThat(parameters.get(2).boundBy(keys)).isFalse();
    }

    @Test
    void resolves_types_against_the_target() throws Exception {
      Method echo = Base.class.getMethod("echo", Object.class);
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(echo, new IntegerTarget(), MAP).resolver(new MapResolver()).build();

      assertThat(invoker.parameters().get(0).info().resolvedType()).isEqualTo(Integer.class);
    }

    @Test
    void the_list_cannot_be_changed() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("text"), new Target(), MAP)
              .resolver(new MapResolver())
              .build();

      List<BoundParameter> parameters = invoker.parameters();
      assertThatThrownBy(parameters::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void reports_nullability_and_required_without_require_values() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("all"), new Target(), MAP)
              .resolver(new MapResolver())
              .build();

      assertThat(invoker.parameters())
          .extracting(p -> p.info().name() + ":" + p.required() + ":" + p.nullable())
          .containsExactly(
              "text:false:false",
              "count:true:false",
              "units:false:true",
              "limit:false:true",
              "typeUse:false:true",
              "declared:false:true",
              "unknown:false:false",
              "primitive:true:false");
    }

    @Test
    void reports_required_with_require_values() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("all"), new Target(), MAP)
              .resolver(new MapResolver())
              .requireValues()
              .build();

      assertThat(invoker.parameters())
          .extracting(p -> p.info().name() + ":" + p.required())
          .containsExactly(
              "text:true",
              "count:true",
              "units:false",
              "limit:false",
              "typeUse:false",
              "declared:false",
              "unknown:true",
              "primitive:true");
    }
  }

  @Nested
  class Requiring_values {

    @Test
    void a_missing_required_value_fails_naming_the_parameter() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("text"), new Target(), MAP)
              .resolver(new MapResolver())
              .requireValues()
              .build();

      Map<String, Object> empty = Map.of();
      assertThatThrownBy(() -> invoker.invoke(empty))
          .isInstanceOf(ParameterResolutionException.class)
          .hasMessage("No value for required parameter \"text\" (type java.lang.String)");
    }

    @Test
    void a_present_value_passes() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("text"), new Target(), MAP)
              .resolver(new MapResolver())
              .requireValues()
              .build();

      assertThat(invoker.invoke(Map.of("text", "hi"))).isEqualTo("text=hi");
    }

    @Test
    void a_nullable_parameter_still_receives_null() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("maybe"), new Target(), MAP)
              .resolver(new MapResolver())
              .requireValues()
              .build();

      assertThat(invoker.invoke(Map.of())).isEqualTo("text=null");
    }

    @Test
    void without_the_setting_a_missing_value_is_null() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("text"), new Target(), MAP)
              .resolver(new MapResolver())
              .build();

      assertThat(invoker.invoke(Map.of())).isEqualTo("text=null");
    }
  }

  @Nested
  class Bare_invokers {

    private final MethodInvoker<String> lambda = argument -> argument;

    @Test
    void cannot_report_a_method() {
      assertThatThrownBy(lambda::method)
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining("MethodInvoker.builder");
    }

    @Test
    void cannot_report_a_target_type() {
      assertThatThrownBy(lambda::targetType).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void cannot_report_parameters() {
      assertThatThrownBy(lambda::parameters).isInstanceOf(UnsupportedOperationException.class);
    }
  }

  @Test
  void requires_an_info_and_a_resolver() {
    ParameterInfo info =
        ParameterInfo.of(method("text").getParameters()[0], 0, TypeRef.of(String.class));
    MapResolver resolver = new MapResolver();
    assertThatThrownBy(() -> new BoundParameter(null, resolver, false, false))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("info");
    assertThatThrownBy(() -> new BoundParameter(info, null, false, false))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("resolver");
  }
}
