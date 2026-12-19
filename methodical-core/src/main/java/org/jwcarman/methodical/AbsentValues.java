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

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Decides what a parameter receives when its resolver produces {@code null}: the matching empty
 * value for {@code Optional} types, and a {@link ParameterResolutionException} for primitives,
 * which cannot hold {@code null}. Every other type receives {@code null} unchanged.
 */
final class AbsentValues {

  private AbsentValues() {}

  /**
   * Wraps {@code binding} so a {@code null} result is replaced as described above. Returns {@code
   * binding} itself when the parameter's type can hold {@code null}.
   */
  static <A> ParameterResolver.Binding<A> guard(
      ParameterResolver.Binding<A> binding, ParameterInfo info) {
    Class<?> type = info.resolvedType();
    Object empty = emptyValue(type);
    if (empty != null) {
      return argument -> {
        Object value = binding.resolve(argument);
        return value != null ? value : empty;
      };
    }
    if (type.isPrimitive()) {
      String message =
          String.format(
              "No value for primitive parameter \"%s\" (type %s)", info.name(), type.getName());
      return argument -> {
        Object value = binding.resolve(argument);
        if (value == null) {
          throw new ParameterResolutionException(message);
        }
        return value;
      };
    }
    return binding;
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
