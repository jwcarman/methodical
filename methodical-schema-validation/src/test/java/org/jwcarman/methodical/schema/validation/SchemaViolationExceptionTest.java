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
package org.jwcarman.methodical.schema.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodicalException;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SchemaViolationExceptionTest {

  static class Bookings {
    public void book(String guest) {
      // A fixture.
    }
  }

  private static Method book() throws NoSuchMethodException {
    return Bookings.class.getMethod("book", String.class);
  }

  @Test
  void the_message_names_the_method_and_lists_the_violations() throws Exception {
    SchemaViolationException e =
        new SchemaViolationException(
            book(),
            List.of(new SchemaViolation("", "bad"), new SchemaViolation("/guest", "worse")));

    assertThat(e)
        .isInstanceOf(MethodicalException.class)
        .hasMessage("Argument of Bookings.book breaks its schema:\n(root): bad\n/guest: worse");
  }

  @Test
  void the_violations_are_a_copy() throws Exception {
    List<SchemaViolation> violations = new ArrayList<>(List.of(new SchemaViolation("", "bad")));
    SchemaViolationException e = new SchemaViolationException(book(), violations);
    violations.clear();

    assertThat(e.violations()).containsExactly(new SchemaViolation("", "bad"));
  }

  @Test
  void requires_a_method_and_some_violations() throws Exception {
    Method book = book();
    List<SchemaViolation> none = List.of();
    List<SchemaViolation> one = List.of(new SchemaViolation("", "bad"));

    assertThatThrownBy(() -> new SchemaViolationException(null, one))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("method");
    assertThatThrownBy(() -> new SchemaViolationException(book, null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("violations");
    assertThatThrownBy(() -> new SchemaViolationException(book, none))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("violations is empty");
  }

  @Test
  void at_most_the_limit_is_listed_then_a_count() {
    List<SchemaViolation> many =
        IntStream.range(0, SchemaViolationException.MAX_LINES + 3)
            .mapToObj(i -> new SchemaViolation("/" + i, "bad"))
            .toList();

    List<String> lines = SchemaViolationException.describe(many).lines().toList();

    assertThat(lines).hasSize(SchemaViolationException.MAX_LINES + 1).endsWith("…and 3 more");
  }

  @Test
  void exactly_the_limit_has_no_count() {
    List<SchemaViolation> many =
        IntStream.range(0, SchemaViolationException.MAX_LINES)
            .mapToObj(i -> new SchemaViolation("/" + i, "bad"))
            .toList();

    assertThat(SchemaViolationException.describe(many).lines())
        .hasSize(SchemaViolationException.MAX_LINES);
  }

  @Test
  void a_line_is_made_log_safe_and_cut() {
    String text =
        SchemaViolationException.describe(
            List.of(new SchemaViolation("/x\r\n\u2028\u2029y", "z".repeat(500))));

    assertThat(text)
        .doesNotContain("\r")
        .doesNotContain("\n")
        .doesNotContain("\u2028")
        .doesNotContain("\u2029")
        .startsWith("/xy: zzz")
        .hasSize(SchemaViolationException.MAX_LINE_LENGTH + 3);
  }

  @Test
  void a_line_exactly_the_length_is_not_cut() {
    String message = "z".repeat(SchemaViolationException.MAX_LINE_LENGTH - "/x: ".length());

    assertThat(SchemaViolationException.describe(List.of(new SchemaViolation("/x", message))))
        .isEqualTo("/x: " + message);
  }
}
