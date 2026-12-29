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

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Supplier;

/**
 * View of a single method invocation passed through the interceptor chain.
 *
 * <p>Interceptors receive a {@code MethodInvocation} and decide whether and when to call {@link
 * #proceed()} to continue down the chain. An interceptor may short-circuit (return without calling
 * {@code proceed}), observe, wrap, or retry the invocation.
 *
 * <p>{@link #resolvedParameters()} returns a defensive copy on each call; mutating the returned
 * array is permitted and has no effect on subsequent invocations or on the reflective call itself.
 *
 * <p>Parameters are bound lazily: the resolvers run the first time an interceptor calls {@link
 * #resolvedParameters()}, or when the chain reaches the method. An interceptor that only reads
 * {@link #argument()} therefore runs ahead of the binding, and a binding failure (a {@link
 * ParameterResolutionException}, say) is thrown from {@code resolvedParameters()} or {@code
 * proceed()}, inside the chain, where the interceptors around it see it.
 */
public interface MethodInvocation<A> {

  /** The method being invoked. */
  Method method();

  /** The target instance on which the method is invoked; may be {@code null} for static methods. */
  Object target();

  /** The raw argument passed to {@link org.jwcarman.methodical.MethodInvoker#invoke(Object)}. */
  A argument();

  /**
   * Resolved parameter values, in declaration order. A fresh copy of the internal array is returned
   * on every call — callers may freely mutate the result. The first call binds the parameters, so
   * it throws what a resolver throws.
   */
  Object[] resolvedParameters();

  /**
   * How each parameter of the method gets its value, in declaration order, as {@link
   * MethodInvoker#parameters()} reports it. An interceptor reads this to know the method's
   * parameters without binding them.
   *
   * <p>The default implementation throws {@link UnsupportedOperationException}. Invocations created
   * by a {@link MethodInvoker} built with {@link MethodInvoker#builder} support it; those created
   * by {@link #of} do not.
   *
   * @return one entry per method parameter, in declaration order
   * @throws UnsupportedOperationException if this invocation cannot report its parameters
   */
  default List<BoundParameter> parameters() {
    throw new UnsupportedOperationException(
        "Only an invocation from an invoker built by MethodInvoker.builder(...) reports this");
  }

  /**
   * Continues the interceptor chain.
   *
   * <p>May be called zero, one, or many times. Each call re-runs any remaining interceptors and,
   * ultimately, the reflective method invocation. Most interceptors call this exactly once; retry
   * interceptors may call it in a loop.
   *
   * <p>Thread affinity: implementations may require {@code proceed()} to be called on the same
   * thread that received {@code intercept(...)}. Cross-thread continuations — e.g. handing the
   * invocation to a pool executor and calling {@code proceed()} from the worker thread — are not
   * supported.
   */
  Object proceed();

  /**
   * Constructs a {@code MethodInvocation} for testing or for custom uses.
   *
   * <p>The supplied {@code resolvedParameters} array is defensively copied on construction and on
   * every call to {@link #resolvedParameters()}. {@code continuation} is invoked each time {@link
   * #proceed()} is called.
   */
  static <A> MethodInvocation<A> of(
      Method method,
      Object target,
      A argument,
      Object[] resolvedParameters,
      Supplier<Object> continuation) {
    return new DefaultMethodInvocation<>(
        method, target, argument, resolvedParameters, continuation);
  }
}
