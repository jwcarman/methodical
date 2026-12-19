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
package org.jwcarman.methodical.aopalliance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.Argument;
import org.jwcarman.methodical.MethodInterceptor;
import org.jwcarman.methodical.MethodInvocationException;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.specular.TypeRef;

/**
 * AOP Alliance's {@code MethodInterceptor} and {@code MethodInvocation} share their simple names
 * with Methodical's, so this test imports AOP Alliance's {@code MethodInvocation} and Methodical's
 * {@code MethodInterceptor}, and writes the other two out in full.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AopAllianceInterceptorsTest {

  public static class Greeter {
    public String greet(@Argument String name) {
      return "hello " + name;
    }

    public String fail(@Argument String message) {
      throw new IllegalStateException(message);
    }

    public String failChecked(@Argument String message) throws IOException {
      throw new IOException(message);
    }
  }

  public static class Roster {
    public List<String> names(@Argument List<String> names) {
      return List.copyOf(names);
    }
  }

  /** A checked Throwable that is neither an Exception nor an Error. */
  static final class OddThrowable extends Throwable {
    OddThrowable(String message) {
      super(message);
    }
  }

  private static final Greeter GREETER = new Greeter();

  private static MethodInvoker<String> greeter(
      String methodName, org.aopalliance.intercept.MethodInterceptor interceptor)
      throws NoSuchMethodException {
    Method method = Greeter.class.getMethod(methodName, String.class);
    return MethodInvoker.builder(method, GREETER, String.class)
        .interceptor(AopAllianceInterceptors.adapt(interceptor))
        .build();
  }

  @Nested
  class The_AOP_Alliance_invocation {

    @Test
    void exposes_the_method_as_method_and_static_part() throws Exception {
      AtomicReference<MethodInvocation> seen = new AtomicReference<>();
      greeter("greet", capture(seen)).invoke("world");

      Method greet = Greeter.class.getMethod("greet", String.class);
      assertThat(seen.get().getMethod()).isEqualTo(greet);
      assertThat(seen.get().getStaticPart()).isEqualTo(greet);
    }

    @Test
    void exposes_the_target_as_this() throws Exception {
      AtomicReference<MethodInvocation> seen = new AtomicReference<>();
      greeter("greet", capture(seen)).invoke("world");

      assertThat(seen.get().getThis()).isSameAs(GREETER);
    }

    @Test
    void exposes_the_resolved_parameters_as_arguments() throws Exception {
      AtomicReference<MethodInvocation> seen = new AtomicReference<>();
      greeter("greet", capture(seen)).invoke("world");

      assertThat(seen.get().getArguments()).containsExactly("world");
    }

    @Test
    void returns_the_same_arguments_array_on_every_call() throws Exception {
      AtomicReference<MethodInvocation> seen = new AtomicReference<>();
      greeter("greet", capture(seen)).invoke("world");

      assertThat(seen.get().getArguments()).isSameAs(seen.get().getArguments());
    }

    @Test
    void renders_like_the_methodical_invocation() throws Exception {
      AtomicReference<MethodInvocation> seen = new AtomicReference<>();
      greeter("greet", capture(seen)).invoke("world");

      assertThat(seen.get()).hasToString("MethodInvocation[Greeter.greet]");
    }

    private static org.aopalliance.intercept.MethodInterceptor capture(
        AtomicReference<MethodInvocation> seen) {
      return invocation -> {
        seen.set(invocation);
        return invocation.proceed();
      };
    }
  }

  @Nested
  class Proceeding {

    @Test
    void returns_the_target_result() throws Exception {
      assertThat(greeter("greet", MethodInvocation::proceed).invoke("world"))
          .isEqualTo("hello world");
    }

    @Test
    void lets_the_interceptor_change_the_result() throws Exception {
      MethodInvoker<String> invoker = greeter("greet", invocation -> invocation.proceed() + "!");

      assertThat(invoker.invoke("world")).isEqualTo("hello world!");
    }

    @Test
    void can_be_skipped_to_short_circuit_the_target() throws Exception {
      assertThat(greeter("greet", invocation -> "short-circuited").invoke("world"))
          .isEqualTo("short-circuited");
    }

    @Test
    void can_be_repeated_to_retry() throws Exception {
      MethodInvoker<String> invoker =
          greeter("greet", invocation -> invocation.proceed() + " / " + invocation.proceed());

      assertThat(invoker.invoke("world")).isEqualTo("hello world / hello world");
    }

    @Test
    void runs_the_rest_of_the_methodical_chain() throws Exception {
      List<String> log = new ArrayList<>();
      Method greet = Greeter.class.getMethod("greet", String.class);
      MethodInterceptor<String> inner =
          invocation -> {
            log.add("inner saw " + invocation.resolvedParameters()[0]);
            return invocation.proceed();
          };
      MethodInvoker<String> invoker =
          MethodInvoker.builder(greet, GREETER, String.class)
              .interceptor(
                  AopAllianceInterceptors.adapt(invocation -> {
                    log.add("aop before");
                    Object result = invocation.proceed();
                    log.add("aop after");
                    return result;
                  }))
              .interceptor(inner)
              .build();

      assertThat(invoker.invoke("world")).isEqualTo("hello world");
      assertThat(log).containsExactly("aop before", "inner saw world", "aop after");
    }
  }

  @Nested
  class Changing_the_arguments {

    @Test
    void a_replaced_argument_reaches_the_target() throws Exception {
      MethodInvoker<String> invoker =
          greeter(
              "greet",
              invocation -> {
                invocation.getArguments()[0] = "replaced";
                return invocation.proceed();
              });

      assertThat(invoker.invoke("world")).isEqualTo("hello replaced");
    }

    @Test
    void a_replaced_argument_reaches_the_rest_of_the_chain() throws Exception {
      List<Object> seen = new ArrayList<>();
      Method greet = Greeter.class.getMethod("greet", String.class);
      MethodInvoker<String> invoker =
          MethodInvoker.builder(greet, GREETER, String.class)
              .interceptor(
                  AopAllianceInterceptors.adapt(invocation -> {
                    invocation.getArguments()[0] = "replaced";
                    return invocation.proceed();
                  }))
              .interceptor(invocation -> {
                seen.add(invocation.resolvedParameters()[0]);
                return invocation.proceed();
              })
              .build();

      invoker.invoke("world");

      assertThat(seen).containsExactly("replaced");
    }

    @Test
    void an_argument_changed_in_place_reaches_the_target() throws Exception {
      Method names = Roster.class.getMethod("names", List.class);
      MethodInvoker<List<String>> invoker =
          MethodInvoker.builder(names, new Roster(), new TypeRef<List<String>>() {})
              .interceptor(
                  AopAllianceInterceptors.adapt(invocation -> {
                    ((List<?>) invocation.getArguments()[0]).remove("secret");
                    return invocation.proceed();
                  }))
              .build();

      Object result = invoker.invoke(new ArrayList<>(List.of("alice", "secret", "bob")));

      assertThat(result).isEqualTo(List.of("alice", "bob"));
    }

    @Test
    void unchanged_arguments_do_not_need_replacement_support() throws Exception {
      // MethodInvocation.of(...) cannot replace its parameters, so this passes only if the
      // adapter continues with plain proceed() when nothing was replaced.
      Method greet = Greeter.class.getMethod("greet", String.class);
      org.jwcarman.methodical.MethodInvocation<String> invocation =
          org.jwcarman.methodical.MethodInvocation.of(
              greet, GREETER, "world", new Object[] {"world"}, () -> "continued");
      MethodInterceptor<String> adapter = AopAllianceInterceptors.adapt(MethodInvocation::proceed);

      assertThat(adapter.intercept(invocation)).isEqualTo("continued");
    }
  }

  @Nested
  class When_something_throws {

    @Test
    void an_unchecked_exception_from_the_interceptor_propagates_unchanged() throws Exception {
      IllegalStateException failure = new IllegalStateException("rejected");
      MethodInvoker<String> invoker =
          greeter(
              "greet",
              invocation -> {
                throw failure;
              });

      assertThatThrownBy(() -> invoker.invoke("world")).isSameAs(failure);
    }

    @Test
    void an_error_from_the_interceptor_propagates_unchanged() throws Exception {
      AssertionError failure = new AssertionError("broken");
      MethodInvoker<String> invoker =
          greeter(
              "greet",
              invocation -> {
                throw failure;
              });

      assertThatThrownBy(() -> invoker.invoke("world")).isSameAs(failure);
    }

    @Test
    void a_checked_exception_from_the_interceptor_is_wrapped() throws Exception {
      IOException failure = new IOException("disk full");
      MethodInvoker<String> invoker =
          greeter(
              "greet",
              invocation -> {
                throw failure;
              });

      assertThatThrownBy(() -> invoker.invoke("world"))
          .isExactlyInstanceOf(MethodInvocationException.class)
          .hasMessage("AOP Alliance interceptor failed: disk full")
          .hasCause(failure);
    }

    @Test
    void a_throwable_that_is_neither_exception_nor_error_is_wrapped() throws Exception {
      OddThrowable failure = new OddThrowable("odd");
      MethodInvoker<String> invoker =
          greeter(
              "greet",
              invocation -> {
                throw failure;
              });

      assertThatThrownBy(() -> invoker.invoke("world"))
          .isExactlyInstanceOf(MethodInvocationException.class)
          .hasMessage("AOP Alliance interceptor failed: odd")
          .hasCause(failure);
    }

    @Test
    void an_unchecked_exception_from_the_target_passes_through_the_interceptor() throws Exception {
      MethodInvoker<String> invoker = greeter("fail", MethodInvocation::proceed);

      assertThatThrownBy(() -> invoker.invoke("boom"))
          .isExactlyInstanceOf(IllegalStateException.class)
          .hasMessage("boom");
    }

    @Test
    void a_checked_exception_from_the_target_is_wrapped_once_by_methodical() throws Exception {
      MethodInvoker<String> invoker = greeter("failChecked", MethodInvocation::proceed);

      assertThatThrownBy(() -> invoker.invoke("boom"))
          .isExactlyInstanceOf(MethodInvocationException.class)
          .hasMessage("Method invocation failed: boom")
          .hasCauseExactlyInstanceOf(IOException.class);
    }
  }

  @Nested
  class Creating_the_adapter {

    @Test
    void rejects_a_null_interceptor() {
      assertThatThrownBy(() -> AopAllianceInterceptors.adapt(null))
          .isExactlyInstanceOf(NullPointerException.class)
          .hasMessage("interceptor");
    }

    @Test
    void describes_itself_by_the_interceptor_it_runs() throws Exception {
      org.aopalliance.intercept.MethodInterceptor interceptor =
          new org.aopalliance.intercept.MethodInterceptor() {
            @Override
            public Object invoke(MethodInvocation invocation) throws Throwable {
              return invocation.proceed();
            }

            @Override
            public String toString() {
              return "audit";
            }
          };

      MethodInvoker<String> invoker = greeter("greet", interceptor);

      assertThat(AopAllianceInterceptors.<String>adapt(interceptor))
          .hasToString("Runs AOP Alliance interceptor audit");
      assertThat(invoker.describe().interceptors())
          .containsExactly("Runs AOP Alliance interceptor audit");
    }
  }
}
