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

/**
 * Makes the {@link MethodInterceptor} for one invoker, when {@link MethodInvoker.Builder#build()}
 * has bound its parameters. Register one with {@link
 * MethodInvoker.Builder#interceptorFactory(MethodInterceptorFactory)}.
 *
 * <p>Use a factory when an interceptor prepares something that depends on the method or its bound
 * parameters, such as a compiled schema: {@link #create} runs once per invoker, so the interceptor
 * it returns can hold what it prepared in final fields and do no lookup per call. A factory may be
 * shared by any number of builders. An interceptor that prepares nothing needs no factory: {@link
 * MethodInvoker.Builder#interceptor(MethodInterceptor)} registers it as is.
 *
 * @param <A> the argument type of the invokers it serves
 */
@FunctionalInterface
public interface MethodInterceptorFactory<A> {

  /**
   * Makes the interceptor for one invoker.
   *
   * @param method the invoker's method, target type and bound parameters
   * @return the interceptor; not {@code null}
   */
  MethodInterceptor<? super A> create(BoundMethod method);
}
