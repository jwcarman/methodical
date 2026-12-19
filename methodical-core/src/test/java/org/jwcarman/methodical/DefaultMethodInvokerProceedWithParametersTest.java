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
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DefaultMethodInvokerProceedWithParametersTest {

  public static class Greeter {
    public String greet(@Argument String name) {
      return "hello " + name;
    }
  }

  @SafeVarargs
  private static MethodInvoker<String> invoker(MethodInterceptor<String>... interceptors)
      throws NoSuchMethodException {
    Method method = Greeter.class.getMethod("greet", String.class);
    MethodInvoker.Builder<String> builder =
        MethodInvoker.builder(method, new Greeter(), String.class);
    for (MethodInterceptor<String> interceptor : interceptors) {
      builder.interceptor(interceptor);
    }
    return builder.build();
  }

  @Nested
  class When_the_replacement_has_one_value_per_parameter {

    @Test
    void the_target_receives_the_replacement_values() throws Exception {
      MethodInvoker<String> invoker =
          invoker(invocation -> invocation.proceed(new Object[] {"replaced"}));

      assertThat(invoker.invoke("original")).isEqualTo("hello replaced");
    }

    @Test
    void downstream_interceptors_see_the_replacement_values() throws Exception {
      List<Object> seen = new ArrayList<>();
      MethodInvoker<String> invoker =
          invoker(
              invocation -> invocation.proceed(new Object[] {"replaced"}),
              invocation -> {
                seen.add(invocation.resolvedParameters()[0]);
                return invocation.proceed();
              });

      invoker.invoke("original");

      assertThat(seen).containsExactly("replaced");
    }

    @Test
    void changing_the_array_after_the_call_has_no_effect() throws Exception {
      Object[] replacement = {"replaced"};
      List<Object> seen = new ArrayList<>();
      MethodInvoker<String> invoker =
          invoker(
              invocation -> invocation.proceed(replacement),
              invocation -> {
                replacement[0] = "changed later";
                seen.add(invocation.resolvedParameters()[0]);
                return invocation.proceed();
              });

      assertThat(invoker.invoke("original")).isEqualTo("hello replaced");
      assertThat(seen).containsExactly("replaced");
    }

    @Test
    void the_previous_values_are_restored_once_the_call_returns() throws Exception {
      List<Object> seen = new ArrayList<>();
      MethodInvoker<String> invoker =
          invoker(invocation -> {
            Object replaced = invocation.proceed(new Object[] {"replaced"});
            seen.add(invocation.resolvedParameters()[0]);
            return replaced + " then " + invocation.proceed();
          });

      assertThat(invoker.invoke("original")).isEqualTo("hello replaced then hello original");
      assertThat(seen).containsExactly("original");
    }

    @Test
    void the_previous_values_are_restored_when_the_chain_throws() throws Exception {
      List<Object> seen = new ArrayList<>();
      MethodInvoker<String> invoker =
          invoker(
              invocation -> {
                try {
                  return invocation.proceed(new Object[] {"replaced"});
                } catch (IllegalStateException _) {
                  seen.add(invocation.resolvedParameters()[0]);
                  return invocation.proceed();
                }
              },
              invocation -> {
                if ("replaced".equals(invocation.resolvedParameters()[0])) {
                  throw new IllegalStateException("rejected");
                }
                return invocation.proceed();
              });

      assertThat(invoker.invoke("original")).isEqualTo("hello original");
      assertThat(seen).containsExactly("original");
    }
  }

  @Nested
  class When_the_replacement_is_invalid {

    @Test
    void a_null_array_is_rejected() throws Exception {
      MethodInvoker<String> invoker = invoker(invocation -> invocation.proceed(null));

      assertThatThrownBy(() -> invoker.invoke("original"))
          .isExactlyInstanceOf(NullPointerException.class)
          .hasMessage("resolvedParameters");
    }

    @Test
    void an_array_of_the_wrong_length_is_rejected() throws Exception {
      MethodInvoker<String> invoker =
          invoker(invocation -> invocation.proceed(new Object[] {"a", "b"}));

      assertThatThrownBy(() -> invoker.invoke("original"))
          .isExactlyInstanceOf(IllegalArgumentException.class)
          .hasMessage(
              "Expected 1 parameter value(s) for MethodInvocation[Greeter.greet] but got 2");
    }
  }

  @Nested
  class When_the_invocation_was_created_by_of {

    @Test
    void replacing_the_parameters_is_unsupported() throws Exception {
      Method method = Greeter.class.getMethod("greet", String.class);
      MethodInvocation<String> invocation =
          MethodInvocation.of(method, new Greeter(), "a", new Object[] {"a"}, () -> "result");
      Object[] replacement = {"b"};

      assertThatThrownBy(() -> invocation.proceed(replacement))
          .isExactlyInstanceOf(UnsupportedOperationException.class)
          .hasMessage("This MethodInvocation does not support replacing its parameters");
    }
  }
}
