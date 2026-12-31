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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How Java reads a regular expression: it first takes the quotations out, whatever they are in the
 * middle of, and then reads what is left.
 */
final class RegularExpressions {

  /** A quotation, which ends at {@code \E} or with the expression, or another escape. */
  private static final Pattern QUOTATION =
      Pattern.compile("\\\\Q(?<quoted>.*?)(?:\\\\E|(?<open>\\z))|\\\\.", Pattern.DOTALL);

  private static final Pattern QUOTED_PUNCTUATION = Pattern.compile("[\\p{ASCII}&&[^a-zA-Z0-9]]");

  /**
   * In an expression without quotations, what decides how the text after it is read: an escape,
   * {@code \c} taking any character after it; either end of a character class, a {@code ]} right
   * after its start being an ordinary character; and flags that turn comments on.
   */
  private static final Pattern TOKEN =
      Pattern.compile(
          "\\\\c.|\\\\.|(?<start>\\[\\^?]?)|(?<end>])|(?<comments>\\(\\?[a-zA-Z]*x)",
          Pattern.DOTALL);

  private RegularExpressions() {}

  /** Whether {@code regexp} turns comments on, as {@code (?x)} does, for any part of itself. */
  static boolean turnsOnComments(String regexp) {
    int classes = 0;
    Matcher token = TOKEN.matcher(withoutQuotations(regexp));
    while (token.find()) {
      if (token.group("start") != null) {
        classes++;
      } else if (token.group("end") != null) {
        classes = Math.max(0, classes - 1);
      } else if (token.group("comments") != null && classes == 0) {
        return true;
      }
    }
    return false;
  }

  /** {@code regexp} with a quotation it leaves open ({@code \Q} without {@code \E}) ended. */
  static String endingQuotation(String regexp) {
    boolean open =
        QUOTATION.matcher(regexp).results().anyMatch(match -> match.group("open") != null);
    return open ? regexp + "\\E" : regexp;
  }

  /** {@code regexp} with the punctuation in each quotation escaped instead. */
  private static String withoutQuotations(String regexp) {
    return QUOTATION
        .matcher(regexp)
        .replaceAll(match -> {
          String quoted = match.group("quoted");
          return Matcher.quoteReplacement(
              quoted == null
                  ? match.group()
                  : QUOTED_PUNCTUATION.matcher(quoted).replaceAll("\\\\$0"));
        });
  }
}
