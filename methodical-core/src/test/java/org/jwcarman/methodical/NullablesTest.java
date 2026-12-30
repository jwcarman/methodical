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

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NullablesTest {

  record Fields(@Nullable String marked, String plain) {}

  @Deprecated
  static void target(@Nullable String marked, String plain) {
    // a parameter list to inspect
  }

  private static Method target() throws NoSuchMethodException {
    return NullablesTest.class.getDeclaredMethod("target", String.class, String.class);
  }

  @Test
  void a_marked_field_is_nullable() throws NoSuchFieldException {
    assertThat(Nullables.isMarkedNullable(Fields.class.getDeclaredField("marked"))).isTrue();
    assertThat(Nullables.isMarkedNullable(Fields.class.getDeclaredField("plain"))).isFalse();
  }

  @Test
  void a_marked_parameter_is_nullable() throws NoSuchMethodException {
    assertThat(Nullables.isMarkedNullable(target().getParameters()[0])).isTrue();
    assertThat(Nullables.isMarkedNullable(target().getParameters()[1])).isFalse();
  }

  @Nullable
  static String markedMethod() {
    return null;
  }

  @Test
  void a_marked_method_is_nullable() throws NoSuchMethodException {
    assertThat(Nullables.isMarkedNullable(NullablesTest.class.getDeclaredMethod("markedMethod")))
        .isTrue();
    assertThat(Nullables.isMarkedNullable(target())).isFalse();
  }

  @Test
  void only_the_known_annotations_count() throws NoSuchMethodException {
    assertThat(Nullables.isNullable(target().getAnnotation(Deprecated.class))).isFalse();
  }
}
