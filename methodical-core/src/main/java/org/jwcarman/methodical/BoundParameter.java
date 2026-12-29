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

/**
 * How one parameter of a built {@link MethodInvoker} gets its value: the parameter's metadata, the
 * resolver that claimed it, and whether a value is required.
 *
 * <p>Use {@link #resolver()} to tell which parameters a particular resolver binds. It is the very
 * instance registered with {@link MethodInvoker.Builder#resolver}, so compare it by identity. A
 * parameter annotated with {@link Argument @Argument} is claimed by an internal resolver, never by
 * a registered one.
 *
 * @param info the parameter's metadata, including the name it is resolved by
 * @param resolver the resolver that claimed the parameter
 * @param required whether the invocation fails when the parameter has no value; see {@link
 *     MethodInvoker.Builder#requireValues()}
 * @param nullable whether the parameter is declared to accept a missing value: an {@code Optional}
 *     of any kind (which receives the empty value), or a non-primitive parameter annotated with a
 *     known {@code @Nullable} (JSpecify's, Jakarta's, JSR-305's, Spring's, JetBrains', the Checker
 *     Framework's, AndroidX's or SpotBugs'), as a declaration or a type-use annotation
 */
public record BoundParameter(
    ParameterInfo info, ParameterResolver<?> resolver, boolean required, boolean nullable) {

  public BoundParameter {
    Objects.requireNonNull(info, "info");
    Objects.requireNonNull(resolver, "resolver");
  }

  /**
   * Whether {@code candidate} is the resolver that claimed this parameter.
   *
   * @param candidate a resolver registered with the invoker's builder
   * @return {@code true} if it is the same instance as {@link #resolver()}
   */
  public boolean boundBy(ParameterResolver<?> candidate) {
    return resolver == candidate;
  }
}
