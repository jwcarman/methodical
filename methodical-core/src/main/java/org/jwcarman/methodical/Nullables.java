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

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Recognizes the {@code @Nullable} annotations Methodical honors, by fully qualified name, so none
 * of them needs to be on the class path: JSpecify's, Jakarta's, JSR-305's, Spring's, JetBrains',
 * the Checker Framework's, AndroidX's and SpotBugs'. Each counts as a declaration annotation or a
 * type-use annotation. A custom resolver or schema generator can use these to treat nullability as
 * {@link MethodInvoker.Builder#requireValues()} does.
 */
public final class Nullables {

  private static final Set<String> ANNOTATIONS =
      Set.of(
          "org.jspecify.annotations.Nullable",
          "jakarta.annotation.Nullable",
          "javax.annotation.Nullable",
          "org.springframework.lang.Nullable",
          "org.jetbrains.annotations.Nullable",
          "org.checkerframework.checker.nullness.qual.Nullable",
          "androidx.annotation.Nullable",
          "edu.umd.cs.findbugs.annotations.Nullable");

  private Nullables() {}

  /**
   * Whether {@code annotation} is one of the known {@code @Nullable} annotations.
   *
   * @param annotation the annotation
   * @return whether it marks a value as nullable
   */
  public static boolean isNullable(Annotation annotation) {
    return ANNOTATIONS.contains(annotation.annotationType().getName());
  }

  /**
   * Whether {@code parameter} is marked with a known {@code @Nullable}, on the parameter or on its
   * type.
   *
   * @param parameter the parameter
   * @return whether it is marked nullable
   */
  public static boolean isMarkedNullable(Parameter parameter) {
    return marked(parameter, parameter.getAnnotatedType());
  }

  /**
   * Whether {@code field} is marked with a known {@code @Nullable}, on the field or on its type. A
   * record component's annotations reach its field.
   *
   * @param field the field
   * @return whether it is marked nullable
   */
  public static boolean isMarkedNullable(Field field) {
    return marked(field, field.getAnnotatedType());
  }

  /**
   * Whether {@code method} is marked with a known {@code @Nullable}, on the method or on the type
   * it returns.
   *
   * @param method the method
   * @return whether what it returns is marked nullable
   */
  public static boolean isMarkedNullable(Method method) {
    return marked(method, method.getAnnotatedReturnType());
  }

  private static boolean marked(AnnotatedElement declaration, AnnotatedType type) {
    return Stream.concat(
            Arrays.stream(declaration.getAnnotations()), Arrays.stream(type.getAnnotations()))
        .anyMatch(Nullables::isNullable);
  }
}
