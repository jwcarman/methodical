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
package org.jwcarman.methodical.jakarta;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import jakarta.validation.executable.ExecutableValidator;
import jakarta.validation.groups.Default;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.Set;
import org.jwcarman.methodical.BoundMethod;
import org.jwcarman.methodical.MethodInterceptor;
import org.jwcarman.methodical.MethodInterceptorFactory;
import org.jwcarman.methodical.MethodInvocation;

/**
 * Makes each invoker's Jakarta Bean Validation interceptor, which validates the parameters before
 * the chain proceeds and the return value after it returns normally, and throws {@link
 * ConstraintViolationException} on any violation.
 *
 * <p>Register it with {@link
 * org.jwcarman.methodical.MethodInvoker.Builder#interceptorFactory(MethodInterceptorFactory)}.
 * Validation groups come from a {@link ValidationGroups} annotation on the method, or else on the
 * target class, and default to {@link Default}; they are resolved once, when the invoker is built.
 * A static method is not validated.
 *
 * <p>It does not depend on the argument type, so it serves a builder of any argument type, and it
 * holds no state of any invoker, so one instance may serve any number of builders.
 */
public final class JakartaValidation implements MethodInterceptorFactory<Object> {

  private static final Class<?>[] DEFAULT_GROUPS = {Default.class};

  private final ExecutableValidator executableValidator;

  public JakartaValidation(Validator validator) {
    this.executableValidator = Objects.requireNonNull(validator, "validator").forExecutables();
  }

  @Override
  public MethodInterceptor<Object> create(BoundMethod method) {
    Method target = method.method();
    String name = target.getDeclaringClass().getSimpleName() + "." + target.getName();
    if (Modifier.isStatic(target.getModifiers())) {
      return new Skipping(name);
    }
    return new Validating(executableValidator, target, name, groups(target, method.targetType()));
  }

  @Override
  public String toString() {
    return "Validates method parameters and return value against Jakarta Bean Validation constraints";
  }

  private static Class<?>[] groups(Method method, Class<?> targetType) {
    ValidationGroups annotation = Annotations.findOnMethod(method, ValidationGroups.class);
    if (annotation == null) {
      annotation = Annotations.findOnClass(targetType, ValidationGroups.class);
    }
    return annotation != null ? annotation.value() : DEFAULT_GROUPS;
  }

  /** The interceptor of one invoker: its method and validation groups. */
  private static final class Validating implements MethodInterceptor<Object> {

    private final ExecutableValidator validator;
    private final Method method;
    private final String name;
    private final Class<?>[] groups;

    Validating(ExecutableValidator validator, Method method, String name, Class<?>[] groups) {
      this.validator = validator;
      this.method = method;
      this.name = name;
      this.groups = groups;
    }

    @Override
    public Object intercept(MethodInvocation<?> invocation) {
      Object target = invocation.target();
      Set<ConstraintViolation<Object>> parameterViolations =
          validator.validateParameters(target, method, invocation.resolvedParameters(), groups);
      if (!parameterViolations.isEmpty()) {
        throw new ConstraintViolationException(parameterViolations);
      }
      Object result = invocation.proceed();
      Set<ConstraintViolation<Object>> returnViolations =
          validator.validateReturnValue(target, method, result, groups);
      if (!returnViolations.isEmpty()) {
        throw new ConstraintViolationException(returnViolations);
      }
      return result;
    }

    @Override
    public String toString() {
      return "Validates the parameters and return value of " + name + " (Jakarta Bean Validation)";
    }
  }

  /** The interceptor of a static method, which Bean Validation does not validate. */
  private record Skipping(String name) implements MethodInterceptor<Object> {

    @Override
    public Object intercept(MethodInvocation<?> invocation) {
      return invocation.proceed();
    }

    @Override
    public String toString() {
      return "Skips Jakarta Bean Validation for static method " + name;
    }
  }
}
