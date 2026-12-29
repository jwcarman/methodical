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
import java.util.Arrays;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Decides what a parameter receives when its resolver produces {@code null}: the matching empty
 * value for {@code Optional} types, and a {@link ParameterResolutionException} for primitives,
 * which cannot hold {@code null}, and for parameters made required by {@link
 * MethodInvoker.Builder#requireValues()}. Every other parameter receives {@code null} unchanged.
 */
final class AbsentValues {

  private AbsentValues() {}

  /**
   * Wraps {@code binding} so a {@code null} result is replaced as described above. Returns {@code
   * binding} itself when the parameter's type can hold {@code null}.
   */
  static <A> ParameterResolver.Binding<A> guard(
      ParameterResolver.Binding<A> binding, ParameterInfo info, boolean requireValues) {
    Class<?> type = info.resolvedType();
    Object empty = emptyValue(type);
    if (empty != null) {
      return argument -> {
        Object value = binding.resolve(argument);
        return value != null ? value : empty;
      };
    }
    if (required(info, requireValues)) {
      String message =
          String.format(
              "No value for %s parameter \"%s\" (type %s)",
              type.isPrimitive() ? "primitive" : "required",
              info.name(),
              info.genericType().getTypeName());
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

  /**
   * The {@code @Nullable} annotations that mark a parameter as accepting a missing value, by fully
   * qualified name, so none of them needs to be on the class path: JSpecify's, Jakarta's,
   * JSR-305's, Spring's, JetBrains', the Checker Framework's, AndroidX's and SpotBugs'.
   */
  static final Set<String> NULLABLE_ANNOTATIONS =
      Set.of(
          "org.jspecify.annotations.Nullable",
          "jakarta.annotation.Nullable",
          "javax.annotation.Nullable",
          "org.springframework.lang.Nullable",
          "org.jetbrains.annotations.Nullable",
          "org.checkerframework.checker.nullness.qual.Nullable",
          "androidx.annotation.Nullable",
          "edu.umd.cs.findbugs.annotations.Nullable");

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
   * kind, or it is not a primitive and carries one of the {@link #NULLABLE_ANNOTATIONS}, as a
   * declaration or a type-use annotation.
   */
  static boolean nullable(ParameterInfo info) {
    Class<?> type = info.resolvedType();
    if (emptyValue(type) != null) {
      return true;
    }
    if (type.isPrimitive()) {
      return false;
    }
    Parameter parameter = info.parameter();
    return Stream.concat(
            Arrays.stream(parameter.getAnnotations()),
            Arrays.stream(parameter.getAnnotatedType().getAnnotations()))
        .anyMatch(a -> NULLABLE_ANNOTATIONS.contains(a.annotationType().getName()));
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
