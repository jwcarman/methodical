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
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Parameters are bound when first needed, so interceptors can run ahead of the binding. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LazyBindingTest {

  public static class Target {
    public String echo(String text) {
      return "echo:" + text;
    }
  }

  /** Binds every parameter to the argument, counting how often it runs; fails on "bad". */
  static final class Counting implements ParameterResolver<String> {
    final AtomicInteger calls = new AtomicInteger();
    int failuresLeft;

    @Override
    public Optional<Binding<String>> bind(ParameterInfo info) {
      return Optional.of(argument -> {
        calls.incrementAndGet();
        if (failuresLeft > 0) {
          failuresLeft--;
          throw new ParameterResolutionException("cannot bind " + argument);
        }
        return argument;
      });
    }
  }

  private final Counting resolver = new Counting();

  private MethodInvoker<String> invoker(MethodInterceptor<? super String> interceptor)
      throws Exception {
    Method echo = Target.class.getMethod("echo", String.class);
    return MethodInvoker.builder(echo, new Target(), String.class)
        .resolver(resolver)
        .interceptor(interceptor)
        .build();
  }

  @Test
  void an_interceptor_that_stops_the_call_binds_nothing() throws Exception {
    MethodInvoker<String> invoker = invoker(invocation -> "refused " + invocation.argument());

    assertThat(invoker.invoke("hi")).isEqualTo("refused hi");
    assertThat(resolver.calls).hasValue(0);
  }

  @Test
  void the_parameters_are_bound_when_the_chain_reaches_the_method() throws Exception {
    List<Integer> seen = new ArrayList<>();
    MethodInvoker<String> invoker =
        invoker(invocation -> {
          seen.add(resolver.calls.get());
          return invocation.proceed();
        });

    assertThat(invoker.invoke("hi")).isEqualTo("echo:hi");
    assertThat(seen).containsExactly(0);
    assertThat(resolver.calls).hasValue(1);
  }

  @Test
  void asking_for_the_values_binds_them_once() throws Exception {
    MethodInvoker<String> invoker =
        invoker(invocation -> {
          assertThat(invocation.resolvedParameters()).containsExactly("hi");
          assertThat(invocation.resolvedParameters()).containsExactly("hi");
          return invocation.proceed();
        });

    assertThat(invoker.invoke("hi")).isEqualTo("echo:hi");
    assertThat(resolver.calls).hasValue(1);
  }

  @Test
  void a_binding_failure_is_seen_by_the_interceptors() throws Exception {
    resolver.failuresLeft = 1;
    MethodInvoker<String> invoker =
        invoker(invocation -> {
          try {
            return invocation.proceed();
          } catch (ParameterResolutionException e) {
            return "caught: " + e.getMessage();
          }
        });

    assertThat(invoker.invoke("hi")).isEqualTo("caught: cannot bind hi");
  }

  @Test
  void a_retry_binds_again_after_a_failure() throws Exception {
    resolver.failuresLeft = 1;
    MethodInvoker<String> invoker =
        invoker(invocation -> {
          try {
            return invocation.proceed();
          } catch (ParameterResolutionException e) {
            return invocation.proceed();
          }
        });

    assertThat(invoker.invoke("hi")).isEqualTo("echo:hi");
    assertThat(resolver.calls).hasValue(2);
  }

  @Test
  void without_interceptors_a_binding_failure_is_thrown_from_invoke() throws Exception {
    resolver.failuresLeft = 1;
    Method echo = Target.class.getMethod("echo", String.class);
    MethodInvoker<String> invoker =
        MethodInvoker.builder(echo, new Target(), String.class).resolver(resolver).build();

    assertThatThrownBy(() -> invoker.invoke("hi"))
        .isInstanceOf(ParameterResolutionException.class)
        .hasMessage("cannot bind hi");
  }

  @Test
  void an_interceptor_sees_the_bound_parameters_without_binding() throws Exception {
    List<BoundParameter> seen = new ArrayList<>();
    MethodInvoker<String> invoker =
        invoker(invocation -> {
          seen.addAll(invocation.parameters());
          return "stopped";
        });

    invoker.invoke("hi");

    assertThat(seen).isEqualTo(invoker.parameters());
    assertThat(seen.get(0).boundBy(resolver)).isTrue();
    assertThat(resolver.calls).hasValue(0);
  }

  @Test
  void a_hand_made_invocation_cannot_report_parameters() throws Exception {
    Method echo = Target.class.getMethod("echo", String.class);
    MethodInvocation<String> invocation =
        MethodInvocation.of(echo, new Target(), "hi", new Object[] {"hi"}, () -> "done");

    assertThatThrownBy(invocation::parameters)
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("MethodInvoker.builder");
  }
}
