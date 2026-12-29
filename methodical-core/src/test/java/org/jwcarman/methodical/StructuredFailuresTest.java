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
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.ParameterResolutionException.Reason;
import org.jwcarman.specular.TypeRef;

/** What binding failures carry, and how a value sent as null reaches the method. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class StructuredFailuresTest {

  private static final TypeRef<Map<String, Object>> MAP = new TypeRef<>() {};

  /** Binds each parameter to the map entry of its name; puts the marker through untouched. */
  static final class MapResolver implements ParameterResolver<Map<String, Object>> {
    @Override
    public Optional<Binding<Map<String, Object>>> bind(ParameterInfo info) {
      return Optional.of(argument -> argument.get(info.name()));
    }
  }

  /** An envelope carrying the map, for {@link ParameterResolver#from}. */
  record Envelope(Map<String, Object> values) {}

  public static class Target {
    public String text(String text) {
      return "text=" + text;
    }

    public String nullable(@Nullable String text) {
      return "nullable=" + text;
    }

    public String count(int n) {
      return "n=" + n;
    }

    public String optional(Optional<String> value) {
      return "optional=" + value.isPresent();
    }

    public String optionalInt(OptionalInt value) {
      return "optionalInt=" + value.isPresent();
    }

    public String optionalLong(OptionalLong value) {
      return "optionalLong=" + value.isPresent();
    }

    public String optionalDouble(OptionalDouble value) {
      return "optionalDouble=" + value.isPresent();
    }
  }

  private static Method method(String name) {
    for (Method candidate : Target.class.getMethods()) {
      if (candidate.getName().equals(name)) {
        return candidate;
      }
    }
    throw new IllegalArgumentException(name);
  }

  private static Map<String, Object> values(String key, Object value) {
    Map<String, Object> values = new HashMap<>();
    values.put(key, value);
    return values;
  }

  private final MapResolver resolver = new MapResolver();

  private MethodInvoker<Map<String, Object>> invoker(String name) {
    return MethodInvoker.builder(method(name), new Target(), MAP)
        .resolver(resolver)
        .requireValues()
        .build();
  }

  @Nested
  class A_value_sent_as_null {

    @Test
    void fails_a_required_parameter_as_null() {
      MethodInvoker<Map<String, Object>> invoker = invoker("text");
      Map<String, Object> sentNull = values("text", ParameterResolver.Binding.NULL);

      ParameterResolutionException e =
          catchThrowableOfType(ParameterResolutionException.class, () -> invoker.invoke(sentNull));

      assertThat(e.reason()).isEqualTo(Reason.NULL);
      assertThat(e).hasMessage("Argument 'text' requires a value");
    }

    @Test
    void fails_a_primitive_parameter_as_null() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("count"), new Target(), MAP).resolver(resolver).build();
      Map<String, Object> sentNull = values("n", ParameterResolver.Binding.NULL);

      assertThatThrownBy(() -> invoker.invoke(sentNull))
          .isInstanceOfSatisfying(
              ParameterResolutionException.class,
              e -> assertThat(e.reason()).isEqualTo(Reason.NULL));
    }

    @Test
    void reaches_a_nullable_parameter_as_null() {
      assertThat(invoker("nullable").invoke(values("text", ParameterResolver.Binding.NULL)))
          .isEqualTo("nullable=null");
    }

    @Test
    void reaches_a_parameter_that_is_not_required_as_null() {
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("text"), new Target(), MAP).resolver(resolver).build();

      assertThat(invoker.invoke(values("text", ParameterResolver.Binding.NULL)))
          .isEqualTo("text=null");
    }

    @Test
    void reaches_every_kind_of_optional_as_empty() {
      Object marker = ParameterResolver.Binding.NULL;
      assertThat(invoker("optional").invoke(values("value", marker))).isEqualTo("optional=false");
      assertThat(invoker("optionalInt").invoke(values("value", marker)))
          .isEqualTo("optionalInt=false");
      assertThat(invoker("optionalLong").invoke(values("value", marker)))
          .isEqualTo("optionalLong=false");
      assertThat(invoker("optionalDouble").invoke(values("value", marker)))
          .isEqualTo("optionalDouble=false");
    }

    @Test
    void is_never_what_an_interceptor_sees() {
      List<Object> seen = new ArrayList<>();
      MethodInvoker<Map<String, Object>> invoker =
          MethodInvoker.builder(method("nullable"), new Target(), MAP)
              .resolver(resolver)
              .interceptor(invocation -> {
                seen.addAll(java.util.Arrays.asList(invocation.resolvedParameters()));
                return invocation.proceed();
              })
              .build();

      invoker.invoke(values("text", ParameterResolver.Binding.NULL));

      assertThat(seen).containsExactly((Object) null);
    }

    @Test
    void passes_through_from_unchanged() {
      ParameterResolver<Envelope> adapted = resolver.from(Envelope::values);
      MethodInvoker<Envelope> invoker =
          MethodInvoker.builder(method("text"), new Target(), Envelope.class)
              .resolver(adapted)
              .requireValues()
              .build();
      Envelope sentNull = new Envelope(values("text", ParameterResolver.Binding.NULL));

      assertThatThrownBy(() -> invoker.invoke(sentNull))
          .isInstanceOfSatisfying(
              ParameterResolutionException.class,
              e -> assertThat(e.reason()).isEqualTo(Reason.NULL));
    }

    @Test
    void names_itself() {
      assertThat(ParameterResolver.Binding.NULL).hasToString("Binding.NULL");
    }
  }

  @Nested
  class A_binding_failure {

    @Test
    void names_the_method_the_parameter_and_the_resolver() {
      MethodInvoker<Map<String, Object>> invoker = invoker("text");
      Map<String, Object> empty = Map.of();

      ParameterResolutionException e =
          catchThrowableOfType(ParameterResolutionException.class, () -> invoker.invoke(empty));

      assertThat(e.reason()).isEqualTo(Reason.MISSING);
      assertThat(e.method()).contains(method("text"));
      assertThat(e.parameter()).get().extracting(ParameterInfo::name).isEqualTo("text");
      assertThat(e.resolver()).get().isSameAs(resolver);
      assertThat(e).hasMessage("No value for argument 'text'");
    }

    @Test
    void names_the_adapter_from_returned_not_the_resolver_inside_it() {
      ParameterResolver<Envelope> adapted = resolver.from(Envelope::values);
      MethodInvoker<Envelope> invoker =
          MethodInvoker.builder(method("text"), new Target(), Envelope.class)
              .resolver(adapted)
              .requireValues()
              .build();
      Envelope empty = new Envelope(Map.of());

      ParameterResolutionException e =
          catchThrowableOfType(ParameterResolutionException.class, () -> invoker.invoke(empty));

      assertThat(e.resolver()).get().isSameAs(adapted);
    }

    @Test
    void keeps_the_context_an_inner_invoker_gave_it() {
      MethodInvoker<Map<String, Object>> inner = invoker("text");
      ParameterResolver<Map<String, Object>> callsInner =
          info -> Optional.of(argument -> inner.invoke(Map.of()));
      MethodInvoker<Map<String, Object>> outer =
          MethodInvoker.builder(method("nullable"), new Target(), MAP).resolver(callsInner).build();
      Map<String, Object> empty = Map.of();

      ParameterResolutionException e =
          catchThrowableOfType(ParameterResolutionException.class, () -> outer.invoke(empty));

      assertThat(e.method()).contains(method("text"));
      assertThat(e.resolver()).get().isSameAs(resolver);
    }
  }

  /** Calls another invoker from its body, as a tool that calls another tool does. */
  public static class Caller {
    MethodInvoker<Map<String, Object>> callee;
    RuntimeException toThrow;

    public String call(String text) {
      if (toThrow != null) {
        throw toThrow;
      }
      return text + ":" + callee.invoke(Map.of());
    }
  }

  @Nested
  class A_failure_inside_the_method_body {

    private MethodInvoker<Map<String, Object>> caller(Caller target) throws Exception {
      return MethodInvoker.builder(Caller.class.getMethod("call", String.class), target, MAP)
          .resolver(resolver)
          .requireValues()
          .build();
    }

    @Test
    void from_another_invoker_arrives_wrapped() throws Exception {
      Caller target = new Caller();
      target.callee = invoker("text");
      MethodInvoker<Map<String, Object>> invoker = caller(target);
      Map<String, Object> arguments = Map.of("text", "hi");

      assertThatThrownBy(() -> invoker.invoke(arguments))
          .isInstanceOf(MethodInvocationException.class)
          .hasMessage("Method invocation failed: No value for argument 'text'")
          .cause()
          .isInstanceOfSatisfying(
              ParameterResolutionException.class,
              e -> assertThat(e.method()).contains(method("text")));
    }

    @Test
    void from_the_same_invoker_arrives_wrapped() throws Exception {
      Caller target = new Caller();
      MethodInvoker<Map<String, Object>> invoker = caller(target);
      target.callee = invoker;
      Map<String, Object> arguments = Map.of("text", "hi");

      assertThatThrownBy(() -> invoker.invoke(arguments))
          .isInstanceOf(MethodInvocationException.class)
          .hasCauseInstanceOf(ParameterResolutionException.class);
    }

    @Test
    void of_any_methodical_kind_arrives_wrapped() throws Exception {
      Caller target = new Caller();
      MethodConfigurationException failure =
          new MethodConfigurationException(method("text"), "broken");
      target.toThrow = failure;
      MethodInvoker<Map<String, Object>> invoker = caller(target);
      Map<String, Object> arguments = Map.of("text", "hi");

      assertThatThrownBy(() -> invoker.invoke(arguments))
          .isInstanceOf(MethodInvocationException.class)
          .hasCause(failure);
    }

    @Test
    void of_another_unchecked_kind_passes_through() throws Exception {
      Caller target = new Caller();
      IllegalStateException failure = new IllegalStateException("boom");
      target.toThrow = failure;
      MethodInvoker<Map<String, Object>> invoker = caller(target);
      Map<String, Object> arguments = Map.of("text", "hi");

      assertThatThrownBy(() -> invoker.invoke(arguments)).isSameAs(failure);
    }
  }

  @Nested
  class The_resolution_exception {

    @Test
    void says_what_was_wrong_without_a_parameter() {
      assertThat(new ParameterResolutionException(Reason.MISSING))
          .hasMessage("No value for argument");
      assertThat(new ParameterResolutionException(Reason.NULL))
          .hasMessage("Argument requires a value");
      assertThat(new ParameterResolutionException(Reason.INVALID))
          .hasMessage("Invalid value for argument");
    }

    @Test
    void adds_what_was_expected() {
      RuntimeException cause = new RuntimeException("detail");
      ParameterResolutionException e =
          new ParameterResolutionException(Reason.INVALID, "integer", cause);

      assertThat(e).hasMessage("Invalid value for argument: expected integer").hasCause(cause);
      assertThat(e.expected()).contains("integer");
    }

    @Test
    void has_no_context_until_an_invoker_gives_it_one() {
      ParameterResolutionException e =
          new ParameterResolutionException(Reason.INVALID, new RuntimeException());

      assertThat(e.expected()).isEmpty();
      assertThat(e.method()).isEmpty();
      assertThat(e.parameter()).isEmpty();
      assertThat(e.resolver()).isEmpty();
    }

    @Test
    void keeps_the_first_context_it_is_given() {
      Method text = method("text");
      Method count = method("count");
      ParameterInfo first = ParameterInfo.of(text.getParameters()[0], 0, TypeRef.of(String.class));
      ParameterInfo second = ParameterInfo.of(count.getParameters()[0], 0, TypeRef.of(int.class));
      MapResolver other = new MapResolver();

      ParameterResolutionException e =
          new ParameterResolutionException(Reason.MISSING)
              .at(text, first, resolver)
              .at(count, second, other);

      assertThat(e.method()).contains(text);
      assertThat(e.parameter()).contains(first);
      assertThat(e.resolver()).get().isSameAs(resolver);
    }

    @Test
    void needs_a_reason() {
      assertThatThrownBy(() -> new ParameterResolutionException(null))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("reason");
    }
  }

  @Nested
  class Locating_a_failure {

    @Test
    void keeps_its_cause_stack_trace_and_suppressed_exceptions() {
      RuntimeException cause = new RuntimeException("detail");
      RuntimeException suppressed = new RuntimeException("also");
      ParameterResolutionException failure =
          new ParameterResolutionException(Reason.INVALID, "integer", cause);
      failure.addSuppressed(suppressed);
      Method text = method("text");
      ParameterInfo info = ParameterInfo.of(text.getParameters()[0], 0, TypeRef.of(String.class));

      ParameterResolutionException located = failure.at(text, info, resolver);

      assertThat(located)
          .hasCause(cause)
          .hasMessage("Invalid value for argument 'text': expected integer");
      assertThat(located.getStackTrace()).isEqualTo(failure.getStackTrace());
      assertThat(located.getSuppressed()).containsExactly(suppressed);
      assertThat(located.expected()).contains("integer");
      assertThat(located.reason()).isEqualTo(Reason.INVALID);
    }
  }

  @Nested
  class The_configuration_exception {

    @Test
    void names_the_method_and_the_parameter_when_no_resolver_binds_it() {
      var builder = MethodInvoker.builder(method("text"), new Target(), MAP);

      MethodConfigurationException e =
          catchThrowableOfType(MethodConfigurationException.class, builder::build);

      assertThat(e.method()).isEqualTo(method("text"));
      assertThat(e.parameter()).get().extracting(ParameterInfo::name).isEqualTo("text");
    }

    @Test
    void can_be_about_the_whole_method() {
      RuntimeException cause = new RuntimeException("detail");
      MethodConfigurationException e =
          new MethodConfigurationException(method("text"), "broken", cause);

      assertThat(e.method()).isEqualTo(method("text"));
      assertThat(e.parameter()).isEmpty();
      assertThat(e).hasMessage("broken").hasCause(cause);
    }

    @Test
    void takes_its_method_from_the_parameter() {
      ParameterInfo info =
          ParameterInfo.of(method("count").getParameters()[0], 0, TypeRef.of(int.class));
      MethodConfigurationException e = new MethodConfigurationException(info, "broken");

      assertThat(e.method()).isEqualTo(method("count"));
      assertThat(e.parameter()).contains(info);
      assertThat(e).hasMessage("broken").hasNoCause();
    }

    @Test
    void refuses_a_constructor_parameter() throws Exception {
      ParameterInfo info =
          ParameterInfo.of(
              Envelope.class.getDeclaredConstructor(Map.class).getParameters()[0],
              0,
              TypeRef.of(Map.class));

      assertThatThrownBy(() -> new MethodConfigurationException(info, "broken"))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageStartingWith("Not a method parameter: ");
    }

    @Test
    void needs_a_method_or_a_parameter() {
      assertThatThrownBy(() -> new MethodConfigurationException((Method) null, "broken"))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("method");
      assertThatThrownBy(() -> new MethodConfigurationException((ParameterInfo) null, "broken"))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("parameter");
    }
  }
}
