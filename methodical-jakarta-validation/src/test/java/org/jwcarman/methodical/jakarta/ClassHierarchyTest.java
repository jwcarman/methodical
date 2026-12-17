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

import static org.assertj.core.api.Assertions.assertThat;

import java.io.Serializable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ClassHierarchyTest {

  interface Root {}

  interface Left extends Root {}

  interface Right extends Root {}

  interface Marker {}

  static class Base implements Right, Marker {}

  static class Middle extends Base implements Left {}

  static class Leaf extends Middle implements Right, Left {}

  enum Color {
    RED {
      @Override
      String label() {
        return "red";
      }
    },
    GREEN;

    String label() {
      return name();
    }
  }

  @Nested
  class Superclasses {

    @Test
    void are_listed_nearest_first_ending_with_object() {
      assertThat(ClassHierarchy.superclasses(Leaf.class))
          .containsExactly(Middle.class, Base.class, Object.class);
    }

    @Test
    void are_empty_for_object() {
      assertThat(ClassHierarchy.superclasses(Object.class)).isEmpty();
    }

    @Test
    void are_empty_for_an_interface() {
      assertThat(ClassHierarchy.superclasses(Left.class)).isEmpty();
    }

    @Test
    void are_empty_for_a_primitive() {
      assertThat(ClassHierarchy.superclasses(int.class)).isEmpty();
    }

    @Test
    void of_an_array_is_object() {
      assertThat(ClassHierarchy.superclasses(String[].class)).containsExactly(Object.class);
    }

    @Test
    void of_an_enum_constant_body_include_its_enum() {
      assertThat(ClassHierarchy.superclasses(Color.RED.getClass()))
          .containsExactly(Color.class, Enum.class, Object.class);
    }
  }

  @Nested
  class Interfaces {

    @Test
    void are_collected_depth_first_once_each_walking_up_the_superclasses() {
      // Leaf declares Right, Left: Right, then Right's Root, then Left (Root already seen).
      // Middle adds nothing new; Base adds Marker.
      assertThat(ClassHierarchy.interfaces(Leaf.class))
          .containsExactly(Right.class, Root.class, Left.class, Marker.class);
    }

    @Test
    void of_an_interface_are_its_superinterfaces() {
      assertThat(ClassHierarchy.interfaces(Left.class)).containsExactly(Root.class);
    }

    @Test
    void include_those_inherited_from_superclasses_only() {
      assertThat(ClassHierarchy.interfaces(Middle.class))
          .containsExactly(Left.class, Root.class, Right.class, Marker.class);
    }

    @Test
    void are_empty_for_a_primitive() {
      assertThat(ClassHierarchy.interfaces(int.class)).isEmpty();
    }

    @Test
    void of_an_array_are_cloneable_and_serializable() {
      assertThat(ClassHierarchy.interfaces(int[].class))
          .containsExactly(Cloneable.class, Serializable.class);
    }
  }
}
