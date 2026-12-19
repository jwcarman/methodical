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

import java.util.Objects;
import org.jwcarman.methodical.MethodInterceptor;
import org.jwcarman.methodical.MethodInvocation;
import org.jwcarman.methodical.MethodInvocationException;

/**
 * Runs AOP Alliance method interceptors as Methodical {@link MethodInterceptor}s, so Spring's own
 * interceptors can wrap a Methodical invocation without a Spring proxy: Spring Security's {@code
 * AuthorizationManagerBeforeMethodInterceptor} ({@code @PreAuthorize}), its {@code @PreFilter} and
 * {@code @PostFilter} interceptors, {@code TransactionInterceptor}, {@code CacheInterceptor} and
 * any other {@code org.aopalliance.intercept.MethodInterceptor}.
 *
 * <p>The AOP Alliance interceptor is handed an {@code org.aopalliance.intercept.MethodInvocation}
 * backed by the Methodical {@link MethodInvocation}:
 *
 * <ul>
 *   <li>{@code getMethod()} and {@code getStaticPart()} return {@link MethodInvocation#method()};
 *   <li>{@code getThis()} returns {@link MethodInvocation#target()};
 *   <li>{@code getArguments()} returns the same array on every call, filled from {@link
 *       MethodInvocation#resolvedParameters()}. Changes to it reach the target: changing an
 *       argument object in place (as {@code @PreFilter} does to a collection) needs nothing more,
 *       and replacing an element of the array makes {@code proceed()} continue the chain through
 *       {@link MethodInvocation#proceed(Object[])};
 *   <li>{@code proceed()} continues the Methodical chain.
 * </ul>
 *
 * <p>The AOP Alliance contract lets an interceptor throw any {@link Throwable}. A {@link
 * RuntimeException} or {@link Error} propagates unchanged; anything else (a checked exception) is
 * wrapped in a {@link MethodInvocationException}, the same exception Methodical uses when the
 * target method throws a checked exception.
 */
public final class AopAllianceInterceptors {

  private AopAllianceInterceptors() {}

  /**
   * Adapts an AOP Alliance interceptor into a Methodical interceptor.
   *
   * <p>The adapter does not depend on the caller-supplied argument type, so it can be registered on
   * any {@link org.jwcarman.methodical.MethodInvoker.Builder}.
   *
   * @param interceptor the AOP Alliance interceptor to run; the parameter type is written out in
   *     full because its simple name is the same as Methodical's {@link MethodInterceptor}
   * @param <A> the argument type of the invoker the adapter is registered on
   * @return a Methodical interceptor that runs {@code interceptor}
   */
  public static <A> MethodInterceptor<A> adapt(
      org.aopalliance.intercept.MethodInterceptor interceptor) {
    return new AopAllianceMethodInterceptor<>(Objects.requireNonNull(interceptor, "interceptor"));
  }
}
