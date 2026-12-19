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

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
import org.aopalliance.intercept.MethodInvocation;

/**
 * The AOP Alliance view of a Methodical invocation, handed to the AOP Alliance interceptor. See
 * {@link AopAllianceInterceptors} for how each method maps.
 *
 * <p>The Methodical type is written out in full because its simple name is the same as AOP
 * Alliance's {@link MethodInvocation}, which this class implements.
 */
final class AopAllianceMethodInvocation implements MethodInvocation {

  private final org.jwcarman.methodical.MethodInvocation<?> invocation;

  /** The values Methodical resolved, kept to tell whether the interceptor replaced any. */
  private final Object[] resolved;

  /** The array the interceptor sees and may change; the same instance on every call. */
  private final Object[] arguments;

  AopAllianceMethodInvocation(org.jwcarman.methodical.MethodInvocation<?> invocation) {
    this.invocation = invocation;
    this.resolved = invocation.resolvedParameters();
    this.arguments = resolved.clone();
  }

  @Override
  public Method getMethod() {
    return invocation.method();
  }

  @Override
  public Object[] getArguments() {
    return arguments;
  }

  @Override
  public Object getThis() {
    return invocation.target();
  }

  @Override
  public AccessibleObject getStaticPart() {
    return invocation.method();
  }

  /**
   * Continues the Methodical chain. When the interceptor has replaced an element of {@link
   * #getArguments()}, the chain continues with the changed array, so the target receives it;
   * otherwise it continues with the values Methodical resolved. Changes made inside an argument
   * object need no help: the target receives the same object.
   */
  @Override
  public Object proceed() {
    if (argumentsReplaced()) {
      return invocation.proceed(arguments);
    }
    return invocation.proceed();
  }

  private boolean argumentsReplaced() {
    for (int i = 0; i < arguments.length; i++) {
      if (arguments[i] != resolved[i]) {
        return true;
      }
    }
    return false;
  }

  @Override
  public String toString() {
    return invocation.toString();
  }
}
