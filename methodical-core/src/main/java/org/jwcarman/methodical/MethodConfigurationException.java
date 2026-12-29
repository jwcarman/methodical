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

import java.io.Serial;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.Optional;

/**
 * Thrown by {@link MethodInvoker.Builder#build()} when a method cannot be invoked as configured: no
 * resolver claims a parameter, an {@link Argument @Argument} parameter cannot take the invoker's
 * argument, a resolver rejects a parameter it claimed, or an interceptor factory cannot set itself
 * up for the method.
 *
 * <p>It means the code is wrong, not the arguments, so its message is written for developers and
 * names types and resolvers freely. It is never thrown while invoking.
 */
public class MethodConfigurationException extends MethodicalException {

  @Serial private static final long serialVersionUID = 1L;

  private final transient Method method;
  private final transient ParameterInfo parameter;

  /**
   * Creates the exception for a failure about the whole method.
   *
   * @param method the method
   * @param message what is wrong
   * @throws NullPointerException if {@code method} is {@code null}
   */
  public MethodConfigurationException(Method method, String message) {
    this(method, message, null);
  }

  /**
   * Creates the exception for a failure about the whole method.
   *
   * @param method the method
   * @param message what is wrong
   * @param cause the underlying failure; may be {@code null}
   * @throws NullPointerException if {@code method} is {@code null}
   */
  public MethodConfigurationException(Method method, String message, Throwable cause) {
    super(message, cause);
    this.method = Objects.requireNonNull(method, "method");
    this.parameter = null;
  }

  /**
   * Creates the exception for a failure about one parameter.
   *
   * @param parameter the parameter
   * @param message what is wrong
   * @throws NullPointerException if {@code parameter} is {@code null}
   * @throws IllegalArgumentException if {@code parameter} is not a method's parameter
   */
  public MethodConfigurationException(ParameterInfo parameter, String message) {
    this(parameter, message, null);
  }

  /**
   * Creates the exception for a failure about one parameter.
   *
   * @param parameter the parameter
   * @param message what is wrong
   * @param cause the underlying failure; may be {@code null}
   * @throws NullPointerException if {@code parameter} is {@code null}
   * @throws IllegalArgumentException if {@code parameter} is not a method's parameter
   */
  public MethodConfigurationException(ParameterInfo parameter, String message, Throwable cause) {
    super(message, cause);
    this.method = declaringMethod(Objects.requireNonNull(parameter, "parameter"));
    this.parameter = parameter;
  }

  /**
   * The method that cannot be invoked as configured.
   *
   * @return the method
   */
  public Method method() {
    return method;
  }

  /**
   * The parameter at fault, when the failure is about one.
   *
   * @return the parameter, or empty for a failure about the whole method
   */
  public Optional<ParameterInfo> parameter() {
    return Optional.ofNullable(parameter);
  }

  private static Method declaringMethod(ParameterInfo parameter) {
    if (parameter.parameter().getDeclaringExecutable() instanceof Method declaring) {
      return declaring;
    }
    throw new IllegalArgumentException("Not a method parameter: " + parameter.parameter());
  }
}
