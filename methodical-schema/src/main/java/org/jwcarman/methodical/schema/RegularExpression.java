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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * A regular expression as Java reads it: Java first takes the quotations out, whatever they are in
 * the middle of, and then reads what is left.
 */
final class RegularExpression {

  /** A quotation, which ends at {@code \E} or with the expression, or another escape. */
  private static final Pattern QUOTATION =
      Pattern.compile("\\\\Q(?<quoted>.*?)(?:\\\\E|\\z)|\\\\.", Pattern.DOTALL);

  /** The two halves of a character, which are two characters to Java if a quotation is between. */
  private static final Pattern SPLIT_CHARACTER =
      Pattern.compile("[\\x{D800}-\\x{DBFF}](?:\\\\[QE])+[\\x{DC00}-\\x{DFFF}]");

  private static final Pattern PUNCTUATION = Pattern.compile("[\\p{ASCII}&&[^a-zA-Z0-9]]");

  private static final Pattern SYNTAX = Pattern.compile("[\\^$\\\\.*+?()\\[\\]{}|]");

  private static final Pattern LEADING_DIGIT = Pattern.compile("^(?=[0-9])");

  /**
   * In an expression without quotations, what decides how the text after it is read, or is an
   * anchor: an escape, {@code \c} taking any character after it; either end of a character class, a
   * {@code ]} right after its start being an ordinary character; either end of a group, with the
   * flags it turns on and off; flags for the rest of the group.
   */
  private static final Pattern TOKEN =
      Pattern.compile(
          "\\\\c.|\\\\.|(?<open>\\[\\^?]?)|(?<close>])"
              + "|(?<group>\\((?:\\?(?<on>[a-zA-Z]*)(?:-(?<off>[a-zA-Z]*))?(?<rest>\\))?)?)"
              + "|(?<end>\\))|(?<anchor>\\^[*+?{]?|\\$)",
          Pattern.DOTALL);

  private final String text;
  private final List<Anchor> anchors = new ArrayList<>();
  private final Deque<Boolean> multilineOutside = new ArrayDeque<>();
  private boolean multiline;
  private boolean ignoresCase;
  private boolean hasComments;
  private int classes;

  /**
   * Reads {@code regexp}.
   *
   * @throws PatternSyntaxException if it isn't one
   */
  RegularExpression(String regexp) {
    Pattern.compile(regexp);
    this.text = withoutQuotations(regexp);
    Matcher token = TOKEN.matcher(text);
    while (!hasComments && token.find()) {
      if (token.group("open") != null) {
        classes++;
      } else if (token.group("close") != null) {
        classes = Math.max(0, classes - 1);
      } else if (classes == 0) {
        read(token);
      }
    }
  }

  private void read(Matcher token) {
    if (token.group("anchor") != null) {
      anchors.add(new Anchor(token.group(), token.start(), token.end(), multiline));
    } else if (token.group("end") != null) {
      multiline = multilineOutside.pop();
    } else if (token.group("group") != null) {
      if (token.group("rest") == null) {
        multilineOutside.push(multiline);
      }
      readFlags(orEmpty(token.group("on")), orEmpty(token.group("off")));
    }
  }

  private void readFlags(String on, String off) {
    hasComments = on.contains("x");
    ignoresCase |= on.contains("i");
    multiline = (multiline || on.contains("m")) && !off.contains("m");
  }

  private static String orEmpty(String flags) {
    return flags == null ? "" : flags;
  }

  /** Whether a quotation in {@code regexp} is between the two halves of a character. */
  static boolean splitsCharacter(String regexp) {
    return SPLIT_CHARACTER.matcher(regexp).find();
  }

  /** The expression with the text of its quotations written out. */
  String text() {
    return text;
  }

  /** Whether it turns comments on, as {@code (?x)} does, for any part of itself. */
  boolean hasComments() {
    return hasComments;
  }

  /** Whether it ignores case, as {@code (?i)} has it do, in any part of itself. */
  boolean ignoresCase() {
    return ignoresCase;
  }

  /** Whether what comes after it would be read as {@code (?m)} has it. */
  boolean endsMultiline() {
    return multiline;
  }

  boolean hasAnchor() {
    return !anchors.isEmpty();
  }

  /** Whether an anchor in it is one of each line, by a {@code (?m)} of its own. */
  boolean hasLineAnchor() {
    return anchors.stream().anyMatch(Anchor::ofLine);
  }

  /** Whether it starts with a {@code ^} that isn't repeated and ends with a {@code $}. */
  boolean isAnchored() {
    return anchors.stream().anyMatch(anchor -> anchor.start() == 0 && anchor.is("^"))
        && anchors.stream().anyMatch(anchor -> anchor.end() == text.length() && anchor.is("$"));
  }

  private static String withoutQuotations(String regexp) {
    StringBuilder text = new StringBuilder();
    Matcher token = QUOTATION.matcher(regexp);
    int read = 0;
    boolean afterControl = false;
    while (token.find()) {
      text.append(regexp, read, token.start());
      afterControl &= read == token.start();
      String quoted = token.group("quoted");
      if (quoted == null) {
        text.append(token.group());
        afterControl = token.group().equals("\\c");
      } else {
        String unquoted = afterControl ? unquotedAfterControl(quoted) : unquoted(quoted);
        // Its digit can't join a number before it.
        text.append(
            text.isEmpty() ? unquoted : LEADING_DIGIT.matcher(unquoted).replaceFirst("\\\\x3"));
        afterControl &= quoted.isEmpty();
      }
      read = token.end();
    }
    return text.append(regexp, read, regexp.length()).toString();
  }

  /**
   * Java escapes all punctuation. Other dialects have only syntax escaped, so the rest is written
   * plainly, and what is special just inside a character class by its code.
   */
  private static String unquoted(String quoted) {
    return SYNTAX.matcher(quoted).replaceAll("\\\\$0").replace("-", "\\x2D").replace("&", "\\x26");
  }

  /** After {@code \c}, which takes the next character, only what Java writes means the same. */
  private static String unquotedAfterControl(String quoted) {
    return PUNCTUATION.matcher(quoted).replaceAll("\\\\$0");
  }

  /**
   * A {@code ^}, with the quantifier after it if any, or a {@code $}.
   *
   * @param ofLine whether it is one of each line
   */
  private record Anchor(String text, int start, int end, boolean ofLine) {

    boolean is(String plain) {
      return text.equals(plain);
    }
  }
}
