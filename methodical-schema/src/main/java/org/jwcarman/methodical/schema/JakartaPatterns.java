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
import java.util.stream.Stream;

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
   * ^(?i:[a-z]+)$}. The text of a quotation is written out: {@code \Qa.b\E} becomes {@code ^a\.b$}.
   *
   * @param regexp the regular expression of a {@code @Pattern} or {@code @Email}
   * @param flags its flags; only {@code CASE_INSENSITIVE} and {@code DOTALL} have an equivalent
   * @return the {@code pattern}
   * @throws IllegalArgumentException for any other flag, unless it changes nothing: {@code
   *     MULTILINE} without an anchor, or {@code UNICODE_CASE} when the expression is
   *     case-sensitive. Also for a {@code regexp} that turns on {@code COMMENTS} itself, as {@code
   *     (?x)} does, or {@code MULTILINE} for an anchor, or that isn't a regular expression
   */
  public static String wholeValue(String regexp, Pattern.Flag... flags) {
    RegularExpression expression = new RegularExpression(regexp);
    if (RegularExpression.splitsCharacter(regexp)) {
      throw new IllegalArgumentException(
          ("The regular expression \"%s\" splits a character with a quotation,"
                  + " which has no equivalent in JSON Schema")
              .formatted(regexp));
    }
    if (expression.hasComments()) {
      throw turnedOnInside(Pattern.Flag.COMMENTS, regexp);
    }
    if (expression.hasLineAnchor()) {
      throw turnedOnInside(Pattern.Flag.MULTILINE, regexp);
    }
    String modifiers = modifiers(regexp, expression, flags);
    String text = expression.text();
    if (!modifiers.isEmpty()) {
      return "^(?" + modifiers + ":" + text + ")$";
    }
    if (text.contains("|") || text.startsWith("{") || expression.endsMultiline()) {
      return "^(?:" + text + ")$";
    }
    return expression.isAnchored() ? text : "^" + text + "$";
  }

  private static IllegalArgumentException turnedOnInside(Pattern.Flag flag, String regexp) {
    return new IllegalArgumentException(
        "The flag %s, turned on inside the regular expression \"%s\", has no equivalent in JSON Schema"
            .formatted(flag, regexp));
  }

  private static String modifiers(
      String regexp, RegularExpression expression, Pattern.Flag[] flags) {
    List<Pattern.Flag> given = Stream.of(flags).distinct().toList();
    StringBuilder modifiers = new StringBuilder();
    for (Pattern.Flag flag : given) {
      if (matters(flag, expression, given)) {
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

  /** Whether {@code flag} can change what {@code expression} matches. */
  private static boolean matters(
      Pattern.Flag flag, RegularExpression expression, List<Pattern.Flag> given) {
    return switch (flag) {
      case MULTILINE -> expression.hasAnchor();
      case UNICODE_CASE ->
          given.contains(Pattern.Flag.CASE_INSENSITIVE) || expression.ignoresCase();
      default -> true;
    };
  }
}
