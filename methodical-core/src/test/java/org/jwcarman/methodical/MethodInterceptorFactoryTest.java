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
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MethodInterceptorFactoryTest {

  public static class Target {
    public String join(String a, String b) {
      return a + b;
    }
  }

  private final ParameterResolver<String> echo = info -> Optional.of(argument -> argument);

  private static Method join() throws NoSuchMethodException {
    return Target.class.getMethod("join", String.class, String.class);
  }

  @Test
  void a_factory_is_called_once_at_build_with_the_bound_method() throws Exception {
    List<BoundMethod> seen = new ArrayList<>();
    MethodInvoker<String> invoker =
        MethodInvoker.builder(join(), new Target(), String.class)
            .resolver(echo)
            .interceptorFactory(bound -> {
              seen.add(bound);
              return invocation -> "[" + invocation.proceed() + "]";
            })
            .build();

    assertThat(seen)
        .singleElement()
        .satisfies(bound -> {
          assertThat(bound.method()).isEqualTo(join());
          assertThat(bound.targetType()).isEqualTo(Target.class);
          assertThat(bound.parameters()).isEqualTo(invoker.parameters());
        });
    assertThat(invoker.invoke("x")).isEqualTo("[xx]");
    assertThat(invoker.invoke("y")).isEqualTo("[yy]");
    assertThat(seen).hasSize(1);
  }

  @Test
  void factories_and_interceptors_share_one_order() throws Exception {
    MethodInvoker<String> invoker =
        MethodInvoker.builder(join(), new Target(), String.class)
            .resolver(echo)
            .interceptor(invocation -> "a(" + invocation.proceed() + ")")
            .interceptorFactory(bound -> invocation -> "b(" + invocation.proceed() + ")")
            .interceptor(invocation -> "c(" + invocation.proceed() + ")")
            .build();

    assertThat(invoker.invoke("x")).isEqualTo("a(b(c(xx)))");
  }

  @Test
  void a_factory_for_any_argument_type_serves_a_narrower_builder() throws Exception {
    MethodInterceptorFactory<Object> anything = bound -> MethodInvocation::proceed;

    MethodInvoker<String> invoker =
        MethodInvoker.builder(join(), new Target(), String.class)
            .resolver(echo)
            .interceptorFactory(anything)
            .build();

    assertThat(invoker.invoke("x")).isEqualTo("xx");
  }

  @Test
  void a_factory_returning_null_fails_the_build() throws Exception {
    MethodInvoker.Builder<String> builder =
        MethodInvoker.builder(join(), new Target(), String.class)
            .resolver(echo)
            .interceptorFactory(bound -> null);

    assertThatThrownBy(builder::build)
        .isInstanceOf(NullPointerException.class)
        .hasMessage("an interceptor factory returned null");
  }

  @Test
  void requires_a_factory() throws Exception {
    MethodInvoker.Builder<String> builder =
        MethodInvoker.builder(join(), new Target(), String.class);

    assertThatThrownBy(() -> builder.interceptorFactory(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("factory");
  }

  @Test
  void a_bound_method_requires_its_parts_and_copies_its_parameters() throws Exception {
    Method join = join();
    List<BoundParameter> parameters = new ArrayList<>();
    BoundMethod bound = new BoundMethod(join, Target.class, parameters);
    List<BoundParameter> none = List.of();

    assertThat(bound.parameters()).isNotSameAs(parameters).isEmpty();
    assertThatThrownBy(() -> new BoundMethod(null, Target.class, none))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("method");
    assertThatThrownBy(() -> new BoundMethod(join, null, none))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("targetType");
    assertThatThrownBy(() -> new BoundMethod(join, Target.class, null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("parameters");
  }
}
