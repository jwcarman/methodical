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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Walks a class's supertypes. Each method returns the same elements, in the same order, as the
 * matching Commons Lang {@code ClassUtils} method, so annotation lookup order is unchanged.
 */
final class ClassHierarchy {

  private ClassHierarchy() {}

  /**
   * The superclasses of {@code type}, nearest first, ending with {@code Object}. Empty for {@code
   * Object}, interfaces and primitives.
   */
  static List<Class<?>> superclasses(Class<?> type) {
    List<Class<?>> superclasses = new ArrayList<>();
    for (Class<?> c = type.getSuperclass(); c != null; c = c.getSuperclass()) {
      superclasses.add(c);
    }
    return superclasses;
  }

  /**
   * Every interface {@code type} implements, directly or inherited, each listed once. For {@code
   * type} and then each superclass in turn, its declared interfaces are visited in declaration
   * order, and each newly seen interface is followed at once by its own superinterfaces (depth
   * first).
   */
  static List<Class<?>> interfaces(Class<?> type) {
    Set<Class<?>> found = new LinkedHashSet<>();
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      collectInterfaces(c, found);
    }
    return new ArrayList<>(found);
  }

  private static void collectInterfaces(Class<?> type, Set<Class<?>> found) {
    for (Class<?> iface : type.getInterfaces()) {
      if (found.add(iface)) {
        collectInterfaces(iface, found);
      }
    }
  }
}
