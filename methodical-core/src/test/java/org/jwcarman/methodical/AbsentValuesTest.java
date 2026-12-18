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
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.specular.TypeRef;

/** What a parameter receives when its resolver produces {@code null}. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AbsentValuesTest {

  /** Resolves each parameter by name from a map; a missing key resolves to {@code null}. */
  static class MapResolver implements ParameterResolver<Map<String, Object>> {
    @Override
    public Optional<Binding<Map<String, Object>>> bind(ParameterInfo info) {
      String name = info.name();
      return Optional.of(argument -> argument.get(name));
    }
  }

  public static class Target {
    public String quantity(int qty) {
      return "qty=" + qty;
    }

    public String flag(boolean enabled) {
      return "enabled=" + enabled;
    }

    public String units(Optional<String> units) {
      return "units=" + units.orElse("none");
    }

    public String optionals(OptionalInt i, OptionalLong l, OptionalDouble d) {
      return i.isPresent() + "/" + l.isPresent() + "/" + d.isPresent();
    }

    public String text(String text) {
      return "text=" + text;
    }

    public String boxed(Integer qty) {
      return "qty=" + qty;
    }
  }

  private static MethodInvoker<Map<String, Object>> invoker(String name, Class<?>... types)
      throws Exception {
    Method method = Target.class.getMethod(name, types);
    return MethodInvoker.<Map<String, Object>>builder(
            method, new Target(), new TypeRef<Map<String, Object>>() {})
        .resolver(new MapResolver())
        .build();
  }

  @Test
  void missing_primitive_throws_parameter_resolution_exception_naming_the_parameter()
      throws Exception {
    var invoker = invoker("quantity", int.class);
    assertThatThrownBy(() -> invoker.invoke(Map.of()))
        .isInstanceOf(ParameterResolutionException.class)
        .hasMessage("No value for primitive parameter \"qty\" (type int)");
  }

  @Test
  void missing_boolean_primitive_also_throws() throws Exception {
    var invoker = invoker("flag", boolean.class);
    assertThatThrownBy(() -> invoker.invoke(Map.of()))
        .isInstanceOf(ParameterResolutionException.class)
        .hasMessageContaining("\"enabled\"");
  }

  @Test
  void present_primitive_is_passed_through() throws Exception {
    assertThat(invoker("quantity", int.class).invoke(Map.of("qty", 3))).isEqualTo("qty=3");
  }

  @Test
  void missing_optional_receives_optional_empty() throws Exception {
    assertThat(invoker("units", Optional.class).invoke(Map.of())).isEqualTo("units=none");
  }

  @Test
  void present_optional_is_passed_through() throws Exception {
    assertThat(invoker("units", Optional.class).invoke(Map.of("units", Optional.of("kg"))))
        .isEqualTo("units=kg");
  }

  @Test
  void missing_primitive_optionals_receive_their_empty_values() throws Exception {
    var invoker = invoker("optionals", OptionalInt.class, OptionalLong.class, OptionalDouble.class);
    assertThat(invoker.invoke(Map.of())).isEqualTo("false/false/false");
  }

  @Test
  void present_primitive_optionals_are_passed_through() throws Exception {
    var invoker = invoker("optionals", OptionalInt.class, OptionalLong.class, OptionalDouble.class);
    Map<String, Object> args =
        Map.of("i", OptionalInt.of(1), "l", OptionalLong.of(2), "d", OptionalDouble.of(3));
    assertThat(invoker.invoke(args)).isEqualTo("true/true/true");
  }

  @Test
  void missing_reference_type_still_receives_null() throws Exception {
    assertThat(invoker("text", String.class).invoke(Map.of())).isEqualTo("text=null");
    assertThat(invoker("boxed", Integer.class).invoke(Map.of())).isEqualTo("qty=null");
  }
}
