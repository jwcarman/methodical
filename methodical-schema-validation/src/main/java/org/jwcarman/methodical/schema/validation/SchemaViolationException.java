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

import java.io.Serial;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import org.jwcarman.methodical.MethodicalException;

/**
 * Thrown by an interceptor from {@link SchemaValidation} when an argument breaks the method's JSON
 * Schema, before any parameter is bound.
 *
 * <p>Its message names the method and lists the violations, one per line, made safe to log: control
 * characters are dropped, each line is cut to {@value #MAX_LINE_LENGTH} characters and at most
 * {@value #MAX_LINES} lines are listed. {@link #violations()} has them all.
 */
public class SchemaViolationException extends MethodicalException {

  @Serial private static final long serialVersionUID = 1L;

  /** The most violations the message lists. */
  public static final int MAX_LINES = 20;

  /** The most characters of one violation line the message keeps. */
  public static final int MAX_LINE_LENGTH = 200;

  private static final String CUT = "...";

  private final transient Method method;
  private final transient List<SchemaViolation> violations;

  /**
   * Creates the exception for a call of {@code method}.
   *
   * @param method the method whose argument broke its schema
   * @param violations every violation, in the order the validator found them; not empty
   */
  public SchemaViolationException(Method method, List<SchemaViolation> violations) {
    super(message(method, violations));
    this.method = method;
    this.violations = List.copyOf(violations);
  }

  /**
   * The method whose argument broke its schema: which invoker threw, when one method calls another
   * through a validating invoker.
   */
  public Method method() {
    return method;
  }

  /** Every violation, in the order the validator found them. */
  public List<SchemaViolation> violations() {
    return violations;
  }

  private static String message(Method method, List<SchemaViolation> violations) {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(violations, "violations");
    if (violations.isEmpty()) {
      throw new IllegalArgumentException("violations is empty");
    }
    return "Argument of "
        + method.getDeclaringClass().getSimpleName()
        + "."
        + method.getName()
        + " breaks its schema:\n"
        + describe(violations);
  }

  /**
   * One line per violation, {@code <pointer>: <message>} ({@code (root)} for the root), made safe
   * to log and cut to {@value #MAX_LINE_LENGTH} characters ({@code ...} marks a cut); at most
   * {@value #MAX_LINES} lines, then {@code …and N more}.
   */
  static String describe(List<SchemaViolation> violations) {
    StringBuilder text = new StringBuilder();
    int shown = Math.min(violations.size(), MAX_LINES);
    for (int i = 0; i < shown; i++) {
      SchemaViolation violation = violations.get(i);
      if (i > 0) {
        text.append('\n');
      }
      String where = violation.pointer().isEmpty() ? "(root)" : violation.pointer();
      text.append(logSafe(where + ": " + violation.message()));
    }
    if (violations.size() > shown) {
      text.append("\n…and ").append(violations.size() - shown).append(" more");
    }
    return text.toString();
  }

  /** {@code value} without control or line-separator characters, cut to the line length. */
  private static String logSafe(String value) {
    StringBuilder safe = new StringBuilder(Math.min(value.length(), MAX_LINE_LENGTH));
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (Character.isISOControl(c) || c == '\u2028' || c == '\u2029') {
        continue;
      }
      if (safe.length() == MAX_LINE_LENGTH) {
        return safe.append(CUT).toString();
      }
      safe.append(c);
    }
    return safe.toString();
  }
}
