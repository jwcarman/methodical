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

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import org.jwcarman.specular.TypeRef;

final class Annotations {

  private Annotations() {}

  static <A extends Annotation> A findOnMethod(Method method, Class<A> annotationType) {
    Method target = method.isBridge() ? resolveBridged(method) : method;
    A direct = target.getAnnotation(annotationType);
    if (direct != null) {
      return direct;
    }
    Class<?> declaring = target.getDeclaringClass();
    for (Class<?> superclass : ClassHierarchy.superclasses(declaring)) {
      A found = lookup(superclass, target, annotationType);
      if (found != null) {
        return found;
      }
    }
    for (Class<?> iface : ClassHierarchy.interfaces(declaring)) {
      A found = lookup(iface, target, annotationType);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  static <A extends Annotation> A findOnClass(Class<?> type, Class<A> annotationType) {
    A direct = type.getAnnotation(annotationType);
    if (direct != null) {
      return direct;
    }
    for (Class<?> superclass : ClassHierarchy.superclasses(type)) {
      A found = superclass.getAnnotation(annotationType);
      if (found != null) {
        return found;
      }
    }
    for (Class<?> iface : ClassHierarchy.interfaces(type)) {
      A direct2 = iface.getAnnotation(annotationType);
      if (direct2 != null) {
        return direct2;
      }
    }
    return null;
  }

  private static <A extends Annotation> A lookup(
      Class<?> type, Method target, Class<A> annotationType) {
    for (Method candidate : type.getDeclaredMethods()) {
      if (overrides(target, candidate)) {
        A annotation = candidate.getAnnotation(annotationType);
        if (annotation != null) {
          return annotation;
        }
      }
    }
    return null;
  }

  /**
   * Whether {@code target} overrides {@code candidate}, a method of one of its supertypes: same
   * name, and the same parameter types once the candidate's type variables are resolved against the
   * target's class. A same-arity overload with different parameter types does not count.
   */
  private static boolean overrides(Method target, Method candidate) {
    if (candidate.isBridge()
        || !candidate.getName().equals(target.getName())
        || candidate.getParameterCount() != target.getParameterCount()) {
      return false;
    }
    Class<?> context = target.getDeclaringClass();
    Class<?>[] targetTypes = target.getParameterTypes();
    Parameter[] candidateParameters = candidate.getParameters();
    for (int i = 0; i < candidateParameters.length; i++) {
      Class<?> resolved = TypeRef.parameterType(candidateParameters[i], context).erasure();
      if (!resolved.equals(targetTypes[i])) {
        return false;
      }
    }
    return true;
  }

  private static Method resolveBridged(Method bridge) {
    Class<?> declaring = bridge.getDeclaringClass();
    for (Method candidate : declaring.getDeclaredMethods()) {
      if (!candidate.isBridge()
          && candidate.getName().equals(bridge.getName())
          && candidate.getParameterCount() == bridge.getParameterCount()) {
        return candidate;
      }
    }
    return bridge;
  }
}
