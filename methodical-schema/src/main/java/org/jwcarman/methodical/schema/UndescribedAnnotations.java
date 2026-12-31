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
package org.jwcarman.methodical.schema;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedArrayType;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.AnnotatedWildcardType;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.ClassIntrospector;
import tools.jackson.databind.node.ObjectNode;

/**
 * Finds the annotations written where a schema has no place for what they say, and hands them to
 * the {@linkplain AnnotationLibrary#undescribed libraries}, which may refuse them.
 */
record UndescribedAnnotations(AnnotationLibraries libraries, ObjectMapper mapper) {

  /** Known by name, as {@link org.jwcarman.methodical.Nullables} knows its own. */
  private static final Set<String> NOT_NULL = Set.of("NotNull", "NonNull", "Nonnull");

  /** Those anywhere in {@code type}, but for the ones {@code described} has. */
  void in(AnnotatedType type, List<Annotation> described) {
    if (type == null) {
      return;
    }
    Arrays.stream(type.getAnnotations())
        .filter(annotation -> !described.contains(annotation))
        .forEach(libraries::undescribed);
    parts(type).forEach(part -> in(part, described));
  }

  /**
   * Those in {@code type}, the type of {@code element}, but for {@code element}'s own and the parts
   * that are {@code described}. An annotation on {@code String[] names} is written on its element
   * type too, where it means the array.
   */
  void besides(Set<AnnotatedType> described, AnnotatedElement element, AnnotatedType type) {
    List<Annotation> own = List.of(element.getAnnotations());
    Arrays.stream(type.getAnnotations())
        .filter(annotation -> !own.contains(annotation))
        .forEach(libraries::undescribed);
    boolean arrays = element != type && type instanceof AnnotatedArrayType;
    parts(type)
        .filter(part -> !described.contains(part))
        .forEach(part -> in(part, arrays ? own : List.of()));
  }

  private static Stream<AnnotatedType> parts(AnnotatedType type) {
    return switch (type) {
      case AnnotatedArrayType array -> Stream.of(array.getAnnotatedGenericComponentType());
      case AnnotatedParameterizedType parameterized ->
          Arrays.stream(parameterized.getAnnotatedActualTypeArguments());
      case AnnotatedWildcardType wildcard ->
          Stream.of(wildcard.getAnnotatedUpperBounds(), wildcard.getAnnotatedLowerBounds())
              .flatMap(Arrays::stream);
      default -> Stream.empty();
    };
  }

  /**
   * Those on {@code type} as a whole and inside the supertypes it names, as in {@code class Names
   * extends ArrayList<@NotBlank String>}, and those on a getter of no field; its supertypes'
   * included.
   *
   * @param described the getters of no field that are described
   */
  void on(Class<?> type, Collection<Method> described) {
    try {
      Arrays.stream(type.getDeclaredAnnotations()).forEach(libraries::undescribed);
      in(type.getAnnotatedSuperclass(), List.of());
      Arrays.stream(type.getAnnotatedInterfaces()).forEach(each -> in(each, List.of()));
      getters(type)
          .filter(getter -> !Modifier.isPublic(getter.getModifiers()) || fieldOf(getter) == null)
          .filter(getter -> !described.contains(getter))
          .filter(getter -> !getter.equals(writtenBy(type)))
          .forEach(this::on);
    } catch (IllegalArgumentException e) {
      throw cannotDescribe(type.getName(), e);
    }
    Stream.concat(Stream.of(type.getInterfaces()), Stream.ofNullable(type.getSuperclass()))
        .forEach(supertype -> on(supertype, described));
  }

  /**
   * Those on the method whose value the mapper writes {@code type} as, when it reads something
   * else.
   *
   * @param described the getters that are described
   */
  void onWriting(Class<?> type, Collection<Method> described) {
    try {
      if (writtenBy(type) instanceof Method method && !described.contains(method)) {
        on(method);
      }
    } catch (IllegalArgumentException e) {
      throw cannotDescribe(type.getName(), e);
    }
  }

  /** Those on {@code elements}, which declare something the mapper has no property for. */
  void ofNoProperty(List<AnnotatedElement> elements) {
    for (AnnotatedElement element : elements) {
      try {
        on(element);
      } catch (IllegalArgumentException e) {
        String name =
            element instanceof Parameter parameter
                ? parameter.getName()
                : ((Member) element).getName();
        throw cannotDescribe(
            "'%s' of %s, which the mapper has no property for"
                .formatted(name, PropertyNames.memberOf(element).getDeclaringClass().getName()),
            e);
      }
    }
  }

  private void on(AnnotatedElement element) {
    Arrays.stream(element.getAnnotations()).forEach(libraries::undescribed);
    in(typeOf(element), List.of(element.getAnnotations()));
  }

  /**
   * Those on {@code elements}, which the mapper reads or writes an unwrapped property of {@code
   * type} by. The object it stands for isn't in the JSON, so they can say no more than that it is
   * one.
   */
  void ofUnwrapped(Class<?> type, List<AnnotatedElement> elements) {
    try {
      elements.forEach(element -> {
        notInJson(element);
        in(typeOf(element), List.of(element.getAnnotations()));
      });
    } catch (IllegalArgumentException e) {
      throw cannotDescribe(type.getName(), e);
    }
  }

  /** The type of the value that a field, a getter or a parameter declares. */
  static AnnotatedType typeOf(AnnotatedElement element) {
    return switch (element) {
      case Field field -> field.getAnnotatedType();
      case Method getter -> getter.getAnnotatedReturnType();
      default -> ((Parameter) element).getAnnotatedType();
    };
  }

  /**
   * Those on the fields and getters of {@code type}, which the mapper writes as one {@code value}.
   * What it writes ({@code @JsonValue}) is that value, and so is the one parameter of a constructor
   * or a {@code @JsonCreator} method, so what those say is written into the schema.
   */
  void ofValue(Class<?> type, ObjectNode value) {
    Member accessor = writtenBy(type);
    Member field = accessor instanceof Method getter ? fieldOf(getter) : accessor;
    try {
      creators(type).forEach(creator -> libraries.describe(creator.getParameters()[0], value));
      for (Class<?> each = type; each != null; each = each.getSuperclass()) {
        Stream.<AnnotatedElement>concat(Stream.of(each.getDeclaredFields()), getters(each))
            .forEach(member -> {
              boolean written = member.equals(accessor) || member.equals(field);
              if (written) {
                libraries.describe(member, value);
              } else {
                notInJson(member);
              }
            });
      }
      // Last, since it counts most. It needn't be named as a getter.
      if (accessor instanceof Method getter) {
        libraries.describe(getter, value);
      }
    } catch (IllegalArgumentException e) {
      throw cannotDescribe(type.getName(), e);
    }
  }

  /**
   * Those on {@code element}, whose own value isn't in the JSON. One that only refuses null says
   * nothing about the JSON then, and is left alone.
   */
  private void notInJson(AnnotatedElement element) {
    Arrays.stream(element.getAnnotations())
        .filter(annotation -> !NOT_NULL.contains(annotation.annotationType().getSimpleName()))
        .forEach(libraries::undescribed);
  }

  /** {@code e}, saying what could not be described. */
  static IllegalArgumentException cannotDescribe(String what, IllegalArgumentException e) {
    return new IllegalArgumentException("Cannot describe " + what + ": " + e.getMessage(), e);
  }

  /** The field or method whose value the mapper writes {@code type} as; else null. */
  private Member writtenBy(Class<?> type) {
    ClassIntrospector introspector = mapper.serializationConfig().classIntrospectorInstance();
    JavaType javaType = mapper.getTypeFactory().constructType(type);
    AnnotatedMember accessor =
        introspector
            .introspectForSerialization(javaType, introspector.introspectClassAnnotations(javaType))
            .findJsonValueAccessor();
    return accessor == null ? null : accessor.getMember();
  }

  private static Stream<Executable> creators(Class<?> type) {
    Stream<Method> annotated =
        Arrays.stream(type.getDeclaredMethods())
            .filter(method -> method.isAnnotationPresent(JsonCreator.class));
    return Stream.<Executable>concat(Stream.of(type.getDeclaredConstructors()), annotated)
        .filter(creator -> creator.getParameterCount() == 1);
  }

  /** The getters of {@code type} and its supertypes, one that is overridden included. */
  static Stream<Method> allGetters(Class<?> type) {
    return Stream.concat(
        getters(type),
        Stream.concat(Stream.of(type.getInterfaces()), Stream.ofNullable(type.getSuperclass()))
            .flatMap(UndescribedAnnotations::allGetters));
  }

  private static Stream<Method> getters(Class<?> type) {
    return Arrays.stream(type.getDeclaredMethods())
        .filter(method -> !Modifier.isStatic(method.getModifiers()) && !method.isBridge())
        .filter(method -> method.getParameterCount() == 0)
        .filter(method -> method.getName().matches("(get|is)\\P{Ll}.*"));
  }

  /** The name of the property a getter reads, but for the case of its first letters. */
  static String propertyOf(Method getter) {
    String name = getter.getName();
    // A record's accessor has its component's name, so isOpen() reads isOpen and not open.
    return getter.getDeclaringClass().isRecord()
        ? name
        : name.replaceFirst("^(get|is)(?=\\P{Ll})", "");
  }

  /** The field a getter reads: {@code text} for {@code getText()} or {@code text()}; else null. */
  private static Field fieldOf(Method getter) {
    Class<?> type = getter.getDeclaringClass();
    String property = propertyOf(getter);
    return Arrays.stream(type.getDeclaredFields())
        .filter(field -> field.getName().equalsIgnoreCase(property))
        .findFirst()
        .orElse(null);
  }
}
