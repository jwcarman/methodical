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
import org.jwcarman.specular.TypeRef;

/**
 * A pre-built, reusable handle that invokes a {@link Method} on a target, resolving the method's
 * parameters from a single call-time argument of type {@code A}.
 *
 * <p>Obtain instances via {@link #builder(Method, Object, Class)} or {@link #builder(Method,
 * Object, TypeRef)}. The returned {@link Builder} lets you attach resolvers and interceptors
 * fluently before finalizing with {@link Builder#build()}.
 */
@FunctionalInterface
public interface MethodInvoker<A> {

  /**
   * Resolves parameter values from {@code argument} and invokes the underlying method, returning
   * the method's return value (or {@code null} for {@code void} returns).
   *
   * @param argument the argument the parameters are resolved from
   * @return the method's return value
   * @throws ParameterResolutionException when one of this invoker's parameters cannot be resolved
   * @throws MethodInvocationException when the method throws a checked exception, or a {@link
   *     MethodicalException} (another invoker's failure, say), which it wraps; any other unchecked
   *     exception the method throws passes through unchanged
   */
  Object invoke(A argument);

  /**
   * Returns an inert, human-readable snapshot of what this invoker wraps. Intended for
   * observability surfaces (actuator endpoints, logs, diagnostics) — not for invocation.
   *
   * <p>The default implementation reports the runtime class of this invoker, the SAM method name
   * ({@code "invoke"}), and an empty interceptor list — accurate for bare lambdas and custom
   * implementations that do not override. Implementations with access to the underlying {@link
   * Method} and interceptor chain should override to return a richer descriptor.
   */
  default Descriptor describe() {
    return new Descriptor(getClass().getName(), "invoke", List.of());
  }

  /**
   * Snapshot of the method an invoker wraps, plus a {@code toString()} view of its interceptor
   * chain in registration order (outermost first).
   */
  record Descriptor(String declaringClassName, String methodName, List<String> interceptors) {}

  /**
   * The method this invoker calls.
   *
   * <p>The default implementation throws {@link UnsupportedOperationException}: a bare lambda has
   * no method to report. Invokers built by {@link #builder} support it.
   *
   * @return the invoked method
   * @throws UnsupportedOperationException if this invoker was not built by {@link #builder}
   */
  default Method method() {
    throw notBuilt();
  }

  /**
   * The runtime class of the target the method is called on. Generic parameter and return types are
   * resolved against it, so a method inherited from a generic base class reports the types the
   * target binds.
   *
   * <p>The default implementation throws {@link UnsupportedOperationException}; invokers built by
   * {@link #builder} support it.
   *
   * @return the target's class
   * @throws UnsupportedOperationException if this invoker was not built by {@link #builder}
   */
  default Class<?> targetType() {
    throw notBuilt();
  }

  /**
   * How each parameter gets its value, in declaration order: its metadata (with the name and
   * resolved type the invoker uses), the resolver that claimed it, and whether a value is required.
   * Tools that describe a method, such as a schema generator, read this so their description agrees
   * with how the invoker binds.
   *
   * <p>The default implementation throws {@link UnsupportedOperationException}; invokers built by
   * {@link #builder} support it.
   *
   * @return one entry per method parameter, in declaration order
   * @throws UnsupportedOperationException if this invoker was not built by {@link #builder}
   */
  default List<BoundParameter> parameters() {
    throw notBuilt();
  }

  private static UnsupportedOperationException notBuilt() {
    return new UnsupportedOperationException(
        "Only an invoker built by MethodInvoker.builder(...) reports this");
  }

  /** Starts a fluent build of a {@code MethodInvoker<A>} for {@code method} on {@code target}. */
  static <A> Builder<A> builder(Method method, Object target, Class<A> argumentType) {
    return new DefaultMethodInvokerBuilder<>(method, target, TypeRef.of(argumentType));
  }

  /** Starts a fluent build with a parameterized argument type carried by a {@link TypeRef}. */
  static <A> Builder<A> builder(Method method, Object target, TypeRef<A> argumentType) {
    return new DefaultMethodInvokerBuilder<>(method, target, argumentType);
  }

  /**
   * Fluent builder for a {@link MethodInvoker}.
   *
   * <p>Resolvers and interceptors are added in registration order — the first matching resolver
   * wins, and interceptors run outermost-first around the reflective call. {@link #build()} is the
   * terminal step; it produces a new invoker each call, so the builder can be reused if needed.
   */
  interface Builder<A> {

    /**
     * Register a {@link ParameterResolver}. Later-registered resolvers are tried after earlier
     * ones. Parameters annotated with {@link Argument} receive the raw argument and are never
     * offered to registered resolvers.
     */
    Builder<A> resolver(ParameterResolver<? super A> resolver);

    /**
     * Register a {@link ParameterNameResolver}, which supplies the name each parameter is resolved
     * by ({@link ParameterInfo#name()}). Name resolvers are tried in registration order, and the
     * first name found wins. When none returns a name, {@link Named @Named} is used, then the Java
     * parameter name.
     */
    Builder<A> nameResolver(ParameterNameResolver nameResolver);

    /**
     * Register a {@link MethodInterceptor}. The first interceptor added is the outermost (runs
     * first); the last is innermost (runs closest to the reflective call).
     */
    Builder<A> interceptor(MethodInterceptor<? super A> interceptor);

    /**
     * Register a {@link MethodInterceptorFactory}, which {@link #build()} calls once, after binding
     * the parameters, to make this invoker's interceptor. Factories and interceptors share one
     * order: the first registered is the outermost.
     */
    Builder<A> interceptorFactory(MethodInterceptorFactory<? super A> factory);

    /**
     * Makes a value required for every parameter of reference type that is not marked as nullable.
     * When such a parameter's resolver produces {@code null}, the invocation fails with a {@link
     * ParameterResolutionException} naming the parameter, before the method is called: its reason
     * is {@link ParameterResolutionException.Reason#MISSING MISSING}, or {@link
     * ParameterResolutionException.Reason#NULL NULL} when the value sent binds to {@code null}.
     *
     * <p>A parameter is nullable when it carries a known {@code @Nullable} (JSpecify's, Jakarta's,
     * JSR-305's, Spring's, JetBrains', the Checker Framework's, AndroidX's or SpotBugs'), as a
     * declaration or a type-use annotation; see {@link BoundParameter#nullable()}. {@code Optional}
     * parameters are never required: a missing value becomes the empty value. Primitive parameters
     * are always required, with or without this setting.
     *
     * <p>Without this setting, a parameter of reference type receives {@code null} when its value
     * is missing. {@link BoundParameter#required()} reports the outcome for each parameter.
     */
    Builder<A> requireValues();

    /**
     * Builds the {@link MethodInvoker}. Each call produces an independent invoker.
     *
     * @return the invoker
     * @throws MethodConfigurationException when a parameter cannot be bound or an interceptor
     *     factory cannot set itself up for the method
     */
    MethodInvoker<A> build();
  }
}
