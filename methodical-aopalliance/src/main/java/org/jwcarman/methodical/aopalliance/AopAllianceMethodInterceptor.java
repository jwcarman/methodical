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

import org.jwcarman.methodical.MethodInterceptor;
import org.jwcarman.methodical.MethodInvocation;
import org.jwcarman.methodical.MethodInvocationException;

/**
 * Runs an AOP Alliance interceptor as a Methodical interceptor. See {@link
 * AopAllianceInterceptors#adapt}.
 *
 * <p>The AOP Alliance type is written out in full because its simple name is the same as
 * Methodical's {@link MethodInterceptor}, which this class implements.
 */
final class AopAllianceMethodInterceptor<A> implements MethodInterceptor<A> {

  private final org.aopalliance.intercept.MethodInterceptor delegate;

  AopAllianceMethodInterceptor(org.aopalliance.intercept.MethodInterceptor delegate) {
    this.delegate = delegate;
  }

  @Override
  public Object intercept(MethodInvocation<? extends A> invocation) {
    AopAllianceMethodInvocation joinpoint = new AopAllianceMethodInvocation(invocation);
    // The one place this module catches Throwable: AOP Alliance declares invoke(...) as
    // "throws Throwable", and a Methodical interceptor may throw only unchecked exceptions.
    // Unchecked exceptions and errors pass through untouched; anything else is wrapped. The try
    // block holds only the call that declares Throwable, which is also the case Sonar's S1181
    // ("catch Exception instead of Throwable") exempts, so no suppression is needed.
    try {
      return delegate.invoke(joinpoint);
    } catch (Throwable t) {
      if (t instanceof RuntimeException re) {
        throw re;
      }
      if (t instanceof Error e) {
        throw e;
      }
      throw new MethodInvocationException("AOP Alliance interceptor failed: " + t.getMessage(), t);
    }
  }

  @Override
  public String toString() {
    return "Runs AOP Alliance interceptor " + delegate;
  }
}
