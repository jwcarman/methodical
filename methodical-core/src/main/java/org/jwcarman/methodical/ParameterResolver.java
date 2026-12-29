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

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Produces a per-parameter {@link Binding} at invoker-build time.
 *
 * <p>A resolver's {@link #bind(ParameterInfo)} is called once per parameter when the {@link
 * org.jwcarman.methodical.MethodInvoker} is constructed. Returning {@link Optional#empty()} means
 * "I don't apply to this parameter" (the factory continues down the resolver list). Returning a
 * non-empty {@link Optional} supplies a {@link Binding} that is invoked once per parameter per
 * invocation. Expensive per-parameter setup (reader construction, annotation lookup, name
 * resolution) belongs inside {@code bind} so the binding's {@link Binding#resolve} is as cheap as
 * possible.
 */
@FunctionalInterface
public interface ParameterResolver<A> {

  /**
   * Returns a {@link Binding} for {@code info} if this resolver applies to that parameter, or
   * {@link Optional#empty()} otherwise.
   */
  Optional<Binding<A>> bind(ParameterInfo info);

  /**
   * Returns this resolver for invokers whose argument carries this resolver's argument: each
   * binding reads its value from what {@code argument} returns. Use it when the invoker's argument
   * holds the JSON among other things, such as a request and its body:
   *
   * <pre>{@code
   * record ToolCall(String requestId, JsonNode arguments) {}
   *
   * ParameterResolver<ToolCall> json = new Jackson3ParameterResolver(mapper).from(ToolCall::arguments);
   * }</pre>
   *
   * <p>{@code argument} is not called for a {@code null} argument: this resolver's bindings then
   * receive {@code null}.
   *
   * @param argument reads this resolver's argument out of the invoker's
   * @param <B> the invoker's argument type
   * @return the adapted resolver, which keeps this resolver and {@code argument}
   */
  default <B> Adapted<B, A> from(Function<? super B, ? extends A> argument) {
    return new Adapted<>(this, argument);
  }

  /**
   * A pre-bound resolver for a specific parameter. Holds all per-parameter state needed to produce
   * the value at invocation time — {@link #resolve(Object)} is the hot path and should avoid
   * per-call work beyond consulting the supplied argument.
   *
   * <p>{@link #resolve} returns {@code null} when there is no value, and {@link #NULL} when a value
   * was sent that binds to {@code null}. The invoker treats both the same way for the method, which
   * receives {@code null} or the empty {@code Optional}, but tells them apart when a value is
   * required: {@link ParameterResolutionException.Reason#MISSING} or {@link
   * ParameterResolutionException.Reason#NULL}.
   *
   * @param <A> the invoker's argument type
   */
  @FunctionalInterface
  interface Binding<A> {

    /**
     * Returned by {@link #resolve} when a value was sent and it binds to {@code null}: JSON {@code
     * null}, say, or an empty string for a date. The method never receives it.
     */
    Object NULL = SentNull.INSTANCE;

    /**
     * The parameter's value for {@code argument}.
     *
     * @param argument the invoker's argument
     * @return the value; {@code null} when there is none, or {@link #NULL} when the value sent
     *     binds to {@code null}
     * @throws ParameterResolutionException when the value sent cannot be read
     */
    Object resolve(A argument);
  }

  /** The type of {@link Binding#NULL}. */
  enum SentNull {
    /** The only value. */
    INSTANCE;

    @Override
    public String toString() {
      return "Binding.NULL";
    }
  }

  /**
   * A resolver for arguments of type {@code B}, made by {@link #from(Function)}: it binds what
   * {@code resolver} binds, reading {@code resolver}'s argument out of each {@code B} with {@code
   * argument}.
   *
   * @param resolver the resolver adapted
   * @param argument reads {@code resolver}'s argument out of the invoker's
   * @param <B> the invoker's argument type
   * @param <A> {@code resolver}'s argument type
   */
  record Adapted<B, A>(ParameterResolver<A> resolver, Function<? super B, ? extends A> argument)
      implements ParameterResolver<B> {

    /**
     * Creates the adapted resolver.
     *
     * @throws NullPointerException if either is {@code null}
     */
    public Adapted {
      Objects.requireNonNull(resolver, "resolver");
      Objects.requireNonNull(argument, "argument");
    }

    @Override
    public Optional<Binding<B>> bind(ParameterInfo info) {
      return resolver.bind(info).map(this::adapt);
    }

    /** {@code binding}, reading its argument out of the invoker's. */
    private Binding<B> adapt(Binding<A> binding) {
      return outer -> binding.resolve(outer == null ? null : argument.apply(outer));
    }
  }
}
