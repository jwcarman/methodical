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

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;

/**
 * Jakarta Validation's regular expressions as JSON Schema's {@code pattern}. Jakarta matches the
 * whole value; {@code pattern} is found anywhere in it unless it is anchored.
 */
final class JakartaPatterns {

  private static final String ANY_EMAIL = ".*";

  private JakartaPatterns() {}

  /**
   * The {@code @Pattern}, else a non-default {@code @Email(regexp)}, as {@code pattern}; {@code
   * null} when there is neither. Either annotation may be {@code null}.
   *
   * @throws IllegalArgumentException for a flag {@code pattern} has no equivalent of
   */
  static String of(Pattern pattern, Email email) {
    if (pattern != null) {
      return wholeValue(pattern.regexp(), pattern.flags());
    }
    if (email != null && !ANY_EMAIL.equals(email.regexp())) {
      return wholeValue(email.regexp(), email.flags());
    }
    return null;
  }

  /**
   * {@code regexp} anchored at both ends, in the plainest form that means the same: grouped only
   * for flags or when an alternative could otherwise escape the anchors, and left alone when it is
   * already anchored.
   */
  private static String wholeValue(String regexp, Pattern.Flag[] flags) {
    if (flags.length > 0) {
      return "^(?" + modifiers(regexp, flags) + ":" + regexp + ")$";
    }
    if (regexp.contains("|")) {
      return "^(?:" + regexp + ")$";
    }
    boolean anchored = regexp.startsWith("^") && regexp.endsWith("$") && !regexp.endsWith("\\$");
    return anchored ? regexp : "^" + regexp + "$";
  }

  private static String modifiers(String regexp, Pattern.Flag[] flags) {
    StringBuilder modifiers = new StringBuilder();
    for (Pattern.Flag flag : flags) {
      modifiers.append(
          switch (flag) {
            case CASE_INSENSITIVE -> "i";
            case DOTALL -> "s";
            default ->
                throw new IllegalArgumentException(
                    "The flag %s on the regular expression \"%s\" has no equivalent in JSON Schema"
                        .formatted(flag, regexp));
          });
    }
    return modifiers.toString();
  }
}
