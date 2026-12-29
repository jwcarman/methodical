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
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jwcarman.specular.TypeRef;

/**
 * Default implementation of {@link MethodInvoker.Builder}. Obtained via {@link
 * MethodInvoker#builder(Method, Object, Class)} / {@link MethodInvoker#builder(Method, Object,
 * TypeRef)}.
 */
final class DefaultMethodInvokerBuilder<A> implements MethodInvoker.Builder<A> {

  private final Method method;
  private final Object target;
  private final TypeRef<A> argumentType;
  private final List<ParameterResolver<? super A>> resolvers = new ArrayList<>();
  private final List<MethodInterceptorFactory<? super A>> interceptors = new ArrayList<>();
  private final List<ParameterNameResolver> nameResolvers = new ArrayList<>();
  private boolean requireValues;

  DefaultMethodInvokerBuilder(Method method, Object target, TypeRef<A> argumentType) {
    this.method = Objects.requireNonNull(method, "method");
    this.target = Objects.requireNonNull(target, "target");
    this.argumentType = Objects.requireNonNull(argumentType, "argumentType");
  }

  @Override
  public MethodInvoker.Builder<A> resolver(ParameterResolver<? super A> resolver) {
    resolvers.add(Objects.requireNonNull(resolver, "resolver"));
    return this;
  }

  @Override
  public MethodInvoker.Builder<A> nameResolver(ParameterNameResolver nameResolver) {
    nameResolvers.add(Objects.requireNonNull(nameResolver, "nameResolver"));
    return this;
  }

  @Override
  public MethodInvoker.Builder<A> interceptor(MethodInterceptor<? super A> interceptor) {
    Objects.requireNonNull(interceptor, "interceptor");
    interceptors.add(bound -> interceptor);
    return this;
  }

  @Override
  public MethodInvoker.Builder<A> interceptorFactory(MethodInterceptorFactory<? super A> factory) {
    interceptors.add(Objects.requireNonNull(factory, "factory"));
    return this;
  }

  @Override
  public MethodInvoker.Builder<A> requireValues() {
    this.requireValues = true;
    return this;
  }

  @Override
  public MethodInvoker<A> build() {
    // @Argument is consulted first, so a resolver that binds every parameter (as the JSON
    // resolvers do) cannot claim a parameter that asked for the raw argument.
    List<ParameterResolver<? super A>> effective = new ArrayList<>(resolvers.size() + 1);
    effective.add(new ArgumentParameterResolver<>(argumentType));
    effective.addAll(resolvers);

    Parameter[] parameters = method.getParameters();
    List<ParameterResolver.Binding<? super A>> bindings = new ArrayList<>(parameters.length);
    List<BoundParameter> bound = new ArrayList<>(parameters.length);

    for (int i = 0; i < parameters.length; i++) {
      TypeRef<?> type = TypeRef.parameterType(parameters[i], target.getClass());
      ParameterInfo info = new ParameterInfo(parameters[i], i, nameOf(parameters[i]), type);
      Claim<A> claim = bindParameter(effective, info);
      bindings.add(AbsentValues.guard(claim.binding(), info, requireValues));
      bound.add(
          new BoundParameter(
              info,
              claim.resolver(),
              AbsentValues.required(info, requireValues),
              AbsentValues.nullable(info)));
    }

    BoundMethod boundMethod = new BoundMethod(method, target.getClass(), bound);
    List<MethodInterceptor<? super A>> chain = new ArrayList<>(interceptors.size());
    for (MethodInterceptorFactory<? super A> factory : interceptors) {
      chain.add(
          Objects.requireNonNull(
              factory.create(boundMethod), "an interceptor factory returned null"));
    }
    return new DefaultMethodInvoker<>(
        method, target, bindings, boundMethod.parameters(), List.copyOf(chain));
  }

  private String nameOf(Parameter parameter) {
    for (ParameterNameResolver nameResolver : nameResolvers) {
      Optional<String> name = nameResolver.resolveName(parameter);
      if (name.isPresent()) {
        return name.get();
      }
    }
    return ParameterInfo.defaultName(parameter);
  }

  /** A parameter's binding together with the resolver that produced it. */
  private record Claim<A>(
      ParameterResolver<? super A> resolver, ParameterResolver.Binding<? super A> binding) {}

  private Claim<A> bindParameter(List<ParameterResolver<? super A>> effective, ParameterInfo info) {
    for (ParameterResolver<? super A> resolver : effective) {
      Optional<? extends ParameterResolver.Binding<? super A>> bound = resolver.bind(info);
      if (bound.isPresent()) {
        return new Claim<>(resolver, bound.get());
      }
    }
    throw new MethodConfigurationException(
        info,
        String.format(
            "No resolver found for parameter \"%s\" (type %s) on %s. "
                + "Argument type: %s. Tried: [%s]. "
                + "Hint: annotate with @Argument or add a matching ParameterResolver.",
            info.name(),
            info.genericType().getTypeName(),
            method.getDeclaringClass().getSimpleName() + "." + method.getName(),
            argumentType.type().getTypeName(),
            effective.stream()
                .map(r -> r.getClass().getSimpleName())
                .collect(Collectors.joining(", "))));
  }
}
