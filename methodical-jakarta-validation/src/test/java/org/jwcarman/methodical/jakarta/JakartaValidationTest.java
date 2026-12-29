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
package org.jwcarman.methodical.jakarta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodInvoker;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class JakartaValidationTest {

  interface GroupA {}

  interface GroupB {}

  public static class Service {
    final AtomicInteger calls = new AtomicInteger();

    public String echo(@NotBlank String s) {
      calls.incrementAndGet();
      return s;
    }

    @NotNull
    public String blankReturn() {
      return "";
    }

    @NotNull
    public String nullReturn() {
      return null;
    }

    public static String staticEcho(@NotBlank String s) {
      return s;
    }

    @ValidationGroups({GroupA.class})
    public String groupedEcho(@NotBlank(groups = GroupA.class) String s) {
      return s;
    }

    @ValidationGroups({GroupB.class})
    public String otherGroupEcho(@NotBlank(groups = GroupA.class) String s) {
      return s;
    }
  }

  @ValidationGroups({GroupA.class})
  public static class GroupAService {
    public String echo(@NotBlank(groups = GroupA.class) String s) {
      return s;
    }

    @ValidationGroups({GroupB.class})
    public String methodOverride(@NotBlank(groups = GroupA.class) String s) {
      return s;
    }
  }

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
  private final JakartaValidation validation = new JakartaValidation(validator);

  /** An invoker of {@code name} on {@code target}, each parameter bound to the argument. */
  private MethodInvoker<String> invoker(Object target, String name, Class<?>... types)
      throws Exception {
    Method method = target.getClass().getMethod(name, types);
    return MethodInvoker.builder(method, target, String.class)
        .resolver(info -> Optional.of(argument -> argument))
        .interceptorFactory(validation)
        .build();
  }

  @Test
  void toString_describes_what_it_does() throws Exception {
    assertThat(validation)
        .hasToString(
            "Validates method parameters and return value against Jakarta Bean Validation constraints");
    assertThat(invoker(new Service(), "echo", String.class).describe().interceptors())
        .containsExactly(
            "Validates the parameters and return value of Service.echo (Jakarta Bean Validation)");
    assertThat(invoker(new Service(), "staticEcho", String.class).describe().interceptors())
        .containsExactly("Skips Jakarta Bean Validation for static method Service.staticEcho");
  }

  @Test
  void constructor_rejects_null_validator() {
    assertThatThrownBy(() -> new JakartaValidation(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("validator");
  }

  @Test
  void valid_parameters_pass_through() throws Exception {
    assertThat(invoker(new Service(), "echo", String.class).invoke("hi")).isEqualTo("hi");
  }

  @Test
  void invalid_parameters_throw_and_the_method_is_not_called() throws Exception {
    Service service = new Service();
    MethodInvoker<String> invoker = invoker(service, "echo", String.class);

    assertThatThrownBy(() -> invoker.invoke("")).isInstanceOf(ConstraintViolationException.class);
    assertThat(service.calls).hasValue(0);
  }

  @Test
  void invalid_return_value_throws_constraint_violation() throws Exception {
    MethodInvoker<String> invoker = invoker(new Service(), "nullReturn");

    assertThatThrownBy(() -> invoker.invoke("arg"))
        .isInstanceOf(ConstraintViolationException.class);
  }

  @Test
  void valid_return_value_passes() throws Exception {
    // @NotNull allows an empty string.
    assertThat(invoker(new Service(), "blankReturn").invoke("arg")).isEqualTo("");
  }

  @Test
  void static_method_skips_validation() throws Exception {
    assertThat(invoker(new Service(), "staticEcho", String.class).invoke("")).isEqualTo("");
  }

  @Test
  void method_level_validation_groups_applied() throws Exception {
    MethodInvoker<String> invoker = invoker(new Service(), "groupedEcho", String.class);

    assertThatThrownBy(() -> invoker.invoke("")).isInstanceOf(ConstraintViolationException.class);
  }

  @Test
  void method_level_validation_groups_exclude_others() throws Exception {
    // GroupB is active; the constraint is in GroupA.
    assertThat(invoker(new Service(), "otherGroupEcho", String.class).invoke("")).isEqualTo("");
  }

  @Test
  void class_level_validation_groups_apply_when_the_method_has_none() throws Exception {
    MethodInvoker<String> invoker = invoker(new GroupAService(), "echo", String.class);

    assertThatThrownBy(() -> invoker.invoke("")).isInstanceOf(ConstraintViolationException.class);
  }

  @Test
  void method_level_validation_groups_override_class_level() throws Exception {
    // The method's GroupB wins over the class's GroupA; the constraint is in GroupA.
    assertThat(invoker(new GroupAService(), "methodOverride", String.class).invoke(""))
        .isEqualTo("");
  }

  @Test
  void one_factory_serves_many_invokers_each_with_its_own_groups() throws Exception {
    MethodInvoker<String> grouped = invoker(new Service(), "groupedEcho", String.class);
    MethodInvoker<String> other = invoker(new Service(), "otherGroupEcho", String.class);

    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> grouped.invoke("")).isInstanceOf(ConstraintViolationException.class);
      assertThat(other.invoke("")).isEqualTo("");
    }
  }
}
