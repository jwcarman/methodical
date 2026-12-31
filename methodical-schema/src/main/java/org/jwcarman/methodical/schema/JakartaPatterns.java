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
import java.util.List;

/**
 * Jakarta Validation's regular expressions as JSON Schema's {@code pattern}. Jakarta matches the
 * whole value; {@code pattern} is found anywhere in it unless it is anchored. {@link
 * JakartaValidationAnnotations} writes its patterns this way; use this for a schema you build
 * yourself.
 */
public final class JakartaPatterns {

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
   * {@code regexp} as a {@code pattern} that matches the whole value. It is anchored at both ends
   * in the plainest form that means the same: {@code [a-z]+} becomes {@code ^[a-z]+$}, {@code a|b}
   * becomes {@code ^(?:a|b)$}, and one already anchored is unchanged. With flags it becomes {@code
   * ^(?i:[a-z]+)$}. A quotation left open ({@code \Q} without {@code \E}) is ended first.
   *
   * @param regexp the regular expression of a {@code @Pattern} or {@code @Email}
   * @param flags its flags; only {@code CASE_INSENSITIVE} and {@code DOTALL} have an equivalent
   * @return the {@code pattern}
   * @throws IllegalArgumentException for any other flag, unless it changes nothing: {@code
   *     MULTILINE} without a {@code ^} or {@code $}, or {@code UNICODE_CASE} without {@code
   *     CASE_INSENSITIVE}; and for a {@code regexp} that turns {@code COMMENTS} on itself, as
   *     {@code (?x)} does
   */
  public static String wholeValue(String regexp, Pattern.Flag... flags) {
    if (RegularExpressions.turnsOnComments(regexp)) {
      throw new IllegalArgumentException(
          ("The flag COMMENTS, turned on inside the regular expression \"%s\","
                  + " has no equivalent in JSON Schema")
              .formatted(regexp));
    }
    return anchored(RegularExpressions.endingQuotation(regexp), modifiers(regexp, flags));
  }

  private static String anchored(String regexp, String modifiers) {
    if (!modifiers.isEmpty()) {
      return "^(?" + modifiers + ":" + regexp + ")$";
    }
    if (regexp.contains("|")) {
      return "^(?:" + regexp + ")$";
    }
    boolean anchored = regexp.startsWith("^") && regexp.endsWith("$") && !regexp.endsWith("\\$");
    return anchored ? regexp : "^" + regexp + "$";
  }

  private static String modifiers(String regexp, Pattern.Flag[] flags) {
    List<Pattern.Flag> given = List.of(flags);
    StringBuilder modifiers = new StringBuilder();
    for (Pattern.Flag flag : given) {
      if (matters(flag, regexp, given)) {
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
    }
    return modifiers.toString();
  }

  /** Whether {@code flag} can change what {@code regexp} matches. */
  private static boolean matters(Pattern.Flag flag, String regexp, List<Pattern.Flag> given) {
    return switch (flag) {
      case MULTILINE -> regexp.contains("^") || regexp.contains("$");
      case UNICODE_CASE -> given.contains(Pattern.Flag.CASE_INSENSITIVE);
      default -> true;
    };
  }
}
