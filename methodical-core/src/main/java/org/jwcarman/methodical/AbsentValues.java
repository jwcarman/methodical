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

import java.lang.reflect.Parameter;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Decides what a parameter receives when its resolver produces {@code null} or {@link
 * ParameterResolver.Binding#NULL}: the matching empty value for {@code Optional} types, and a
 * {@link ParameterResolutionException} for primitives, which cannot hold {@code null}, and for
 * parameters made required by {@link MethodInvoker.Builder#requireValues()}. Every other parameter
 * receives {@code null}.
 */
final class AbsentValues {

  private AbsentValues() {}

  /**
   * Wraps {@code binding} so a {@code null} or {@code NULL} result is replaced as described above.
   */
  static <A> ParameterResolver.Binding<A> guard(
      ParameterResolver.Binding<A> binding, ParameterInfo info, boolean requireValues) {
    Object empty = emptyValue(info.resolvedType());
    boolean required = required(info, requireValues);
    return argument -> {
      Object value = binding.resolve(argument);
      if (value != null && value != ParameterResolver.Binding.NULL) {
        return value;
      }
      if (required) {
        throw new ParameterResolutionException(
            value == null
                ? ParameterResolutionException.Reason.MISSING
                : ParameterResolutionException.Reason.NULL);
      }
      return empty;
    };
  }

  /**
   * Whether a parameter must have a value: always for primitives, and for any other type only when
   * {@code requireValues} is set and the parameter is not {@link #nullable nullable}.
   */
  static boolean required(ParameterInfo info, boolean requireValues) {
    if (info.resolvedType().isPrimitive()) {
      return true;
    }
    return requireValues && !nullable(info);
  }

  /**
   * Whether a parameter is declared to accept a missing value: it is an {@code Optional} of any
   * kind, or it is not a primitive and is {@linkplain Nullables#isMarkedNullable(Parameter) marked
   * nullable}.
   */
  static boolean nullable(ParameterInfo info) {
    Class<?> type = info.resolvedType();
    if (emptyValue(type) != null) {
      return true;
    }
    if (type.isPrimitive()) {
      return false;
    }
    return Nullables.isMarkedNullable(info.parameter());
  }

  private static Object emptyValue(Class<?> type) {
    if (type == Optional.class) {
      return Optional.empty();
    }
    if (type == OptionalInt.class) {
      return OptionalInt.empty();
    }
    if (type == OptionalLong.class) {
      return OptionalLong.empty();
    }
    if (type == OptionalDouble.class) {
      return OptionalDouble.empty();
    }
    return null;
  }
}
