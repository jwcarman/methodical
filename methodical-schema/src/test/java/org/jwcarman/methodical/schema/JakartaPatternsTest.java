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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.util.regex.PatternSyntaxException;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** The conversion as a caller building its own schema uses it. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class JakartaPatternsTest {

  @ParameterizedTest
  @CsvSource({
    "[a-z]+, ^[a-z]+$",
    "a|b, ^(?:a|b)$",
    "^a|b$, ^(?:^a|b$)$",
    "^[a-z]+$, ^[a-z]+$",
    "^a, ^^a$",
    "a$, ^a$$",
    "^a\\$, ^^a\\$$",
    "'', ^$"
  })
  void a_regexp_matches_the_whole_value(String regexp, String pattern) {
    assertThat(JakartaPatterns.wholeValue(regexp)).isEqualTo(pattern);
  }

  @Test
  void flags_apply_to_the_regexp_in_the_order_given() {
    assertThat(JakartaPatterns.wholeValue("[a-z]+", Pattern.Flag.CASE_INSENSITIVE))
        .isEqualTo("^(?i:[a-z]+)$");
    assertThat(
            JakartaPatterns.wholeValue("a|.", Pattern.Flag.DOTALL, Pattern.Flag.CASE_INSENSITIVE))
        .isEqualTo("^(?si:a|.)$");
  }

  @ParameterizedTest
  @EnumSource(
      mode = EnumSource.Mode.EXCLUDE,
      names = {"CASE_INSENSITIVE", "DOTALL", "MULTILINE", "UNICODE_CASE"})
  void any_other_flag_is_refused(Pattern.Flag flag) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> JakartaPatterns.wholeValue("a", flag))
        .withMessage(
            "The flag %s on the regular expression \"a\" has no equivalent in JSON Schema", flag);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "(?x)a #c",
        "(?ix)a b",
        "(?xi)a",
        "a(?x) #c",
        "(?x-i)a",
        "(?x:a b)",
        "[a](?x)b",
        "[]a](?x)b",
        "[^]a](?x)b",
        "[a[b]c](?x)d",
        "\\[(?x)b",
        "\\Q[\\E(?x)b",
        "(?x )a #c",
        "(?x\n)a",
        "(\\Q\\E?x)a",
        "(?\\Qx\\E)a",
        "\\c[(?x)a",
        "[\\c\\](?x)a"
      })
  void comments_turned_on_inside_the_regexp_are_refused(String regexp) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> JakartaPatterns.wholeValue(regexp))
        .withMessage(
            "The flag COMMENTS, turned on inside the regular expression \"%s\","
                + " has no equivalent in JSON Schema",
            regexp);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[(?x)]",
        "[]a(?x)]",
        "[a[b](?x)]",
        "\\(?x\\)",
        "[\\c](?x)]",
        "(\\c(?x)",
        "(?<x>a)",
        "(?i-x)a",
        "(?i)x",
        "(?:x)"
      })
  void what_only_looks_like_turning_comments_on_is_kept(String regexp) {
    assertThat(JakartaPatterns.wholeValue(regexp)).isEqualTo("^" + regexp + "$");
  }

  @ParameterizedTest
  @CsvSource({
    "^?a$, ^^?a$$",
    "^*a$, ^^*a$$",
    "^+a$, ^^+a$$",
    "'^{0,1}a$', '^^{0,1}a$$'",
    "^a\\c$, ^^a\\c$$",
    "^a\\\\$, ^a\\\\$",
    "^[$]$, ^[$]$",
    "$, ^$$",
    "^, ^^$",
    "^^, ^^^$",
    "{0}, ^(?:{0})$",
    "^a$b, ^^a$b$",
    "(a)|\\1, ^(?:(a)|\\1)$",
    "$$, ^$$$"
  })
  void only_plain_anchors_at_both_ends_are_enough(String regexp, String pattern) {
    assertThat(JakartaPatterns.wholeValue(regexp)).isEqualTo(pattern);
  }

  @ParameterizedTest
  @CsvSource({
    "a(?m), ^(?:a(?m))$",
    "(?m)[^$], ^(?:(?m)[^$])$",
    "(?im)a\\$, ^(?:(?im)a\\$)$",
    "^a(?m), ^(?:^a(?m))$",
    "(?-m)^a$, ^(?-m)^a$$",
    "^(?m:a)b$, ^(?m:a)b$",
    "(?m:a), ^(?m:a)$",
    "((?m)\\.)a$, ^((?m)\\.)a$$",
    "(a(?m)b(?-m))c$, ^(a(?m)b(?-m))c$$",
    "((?m)a)b$, ^((?m)a)b$$",
    "(?m)a(?-m)$, ^(?m)a(?-m)$$",
    "(?m)a(?i-m:^b)c, ^(?:(?m)a(?i-m:^b)c)$",
    "(?=a)[(]\\((?<n>b)(?m), ^(?:(?=a)[(]\\((?<n>b)(?m))$"
  })
  void lines_turned_on_inside_the_regexp_do_not_reach_the_anchors(String regexp, String pattern) {
    assertThat(JakartaPatterns.wholeValue(regexp)).isEqualTo(pattern);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "(?m)^a",
        "(?m)a$",
        "(?im)^a$",
        "(?m:^a$)",
        "a(?m)|$",
        "(?m)(a)^",
        "(?m)(?i:^a)",
        "(?m)(?-i)^a",
        "(?m)(?:a|^b)"
      })
  void lines_turned_on_inside_a_regexp_with_an_anchor_are_refused(String regexp) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> JakartaPatterns.wholeValue(regexp))
        .withMessage(
            "The flag MULTILINE, turned on inside the regular expression \"%s\","
                + " has no equivalent in JSON Schema",
            regexp);
  }

  @ParameterizedTest
  @CsvSource({"[^a], ^[^a]$", "a\\$, ^a\\$$", "\\Q^\\E, ^\\^$"})
  void multiline_changes_nothing_without_an_anchor(String regexp, String pattern) {
    assertThat(JakartaPatterns.wholeValue(regexp, Pattern.Flag.MULTILINE)).isEqualTo(pattern);
  }

  @ParameterizedTest
  @ValueSource(strings = {"^a", "a$", "(^a)"})
  void multiline_is_refused_with_an_anchor(String regexp) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> JakartaPatterns.wholeValue(regexp, Pattern.Flag.MULTILINE))
        .withMessage(
            "The flag MULTILINE on the regular expression \"%s\" has no equivalent in JSON Schema",
            regexp);
  }

  @Test
  void unicode_case_is_refused_when_the_regexp_ignores_case_itself() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> JakartaPatterns.wholeValue("(?i)é", Pattern.Flag.UNICODE_CASE))
        .withMessage(
            "The flag UNICODE_CASE on the regular expression \"(?i)é\""
                + " has no equivalent in JSON Schema");
    assertThat(JakartaPatterns.wholeValue("(?s)é", Pattern.Flag.UNICODE_CASE)).isEqualTo("^(?s)é$");
  }

  @Test
  void a_flag_given_twice_is_written_once() {
    assertThat(
            JakartaPatterns.wholeValue(
                "a", Pattern.Flag.CASE_INSENSITIVE, Pattern.Flag.CASE_INSENSITIVE))
        .isEqualTo("^(?i:a)$");
  }

  @ParameterizedTest
  @CsvSource({
    "\\Qa.b\\E+, ^a\\.b+$",
    "\\Qa|b, ^(?:a\\|b)$",
    "^\\Qa$, ^^a\\$$",
    "\\Qa\\E\\Qb, ^ab$",
    "\\Qa\\, ^a\\\\$",
    "\\Q, ^$",
    "\\\\Qa, ^\\\\Qa$",
    "\\Q^$\\.*+?()[]{}|\\E, ^(?:\\^\\$\\\\\\.\\*\\+\\?\\(\\)\\[\\]\\{\\}\\|)$",
    "[\\Qa-c&&b\\E], ^[a\\x2Dc\\x26\\x26b]$",
    "\\Q(?x)\\E, ^\\(\\?x\\)$",
    "[\\Q]\\E(?x)], ^[\\](?x)]$",
    "\\Qa b/é\\E, ^a b/é$",
    "\\Q12\\E, ^12$",
    "(a)\\1\\Q12\\E, ^(a)\\1\\x312$",
    "a\\Q٣\\E, ^a٣$",
    "\\c\\Q1, ^\\c\\x31$",
    "\\c\\Q\\E\\Q-, ^\\c\\-$",
    "\\ca\\Q-, ^\\ca\\x2D$",
    "\\c\\Qa\\E\\Q-, ^\\ca\\x2D$",
    "\\\\c\\Qa-b, ^\\\\ca\\x2Db$",
    "\\c\\Q-, ^\\c\\-$"
  })
  void a_quotation_is_written_out(String regexp, String pattern) {
    assertThat(JakartaPatterns.wholeValue(regexp)).isEqualTo(pattern);
  }

  @ParameterizedTest
  @ValueSource(strings = {"\uD83D\\Q\uDE00\\E", "\uD83D\\Q\\E\uDE00", "\\Q\uD83D\\E\uDE00"})
  void a_quotation_that_splits_a_character_is_refused(String regexp) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> JakartaPatterns.wholeValue(regexp))
        .withMessage(
            "The regular expression \"%s\" splits a character with a quotation,"
                + " which has no equivalent in JSON Schema",
            regexp);
  }

  @Test
  void a_whole_character_can_be_quoted() {
    assertThat(JakartaPatterns.wholeValue("\\Q😀\\E😀")).isEqualTo("^😀😀$");
  }

  @ParameterizedTest
  @ValueSource(strings = {"a)", "(a", "[a", "a\\c", "*a"})
  void what_is_not_a_regexp_is_refused(String regexp) {
    assertThatExceptionOfType(PatternSyntaxException.class)
        .isThrownBy(() -> JakartaPatterns.wholeValue(regexp));
  }

  @Test
  void a_quotation_is_written_out_inside_the_flags() {
    assertThat(JakartaPatterns.wholeValue("\\Qa", Pattern.Flag.CASE_INSENSITIVE))
        .isEqualTo("^(?i:a)$");
    assertThat(JakartaPatterns.wholeValue("{0}", Pattern.Flag.CASE_INSENSITIVE))
        .isEqualTo("^(?i:{0})$");
  }

  public record Named(@NotBlank String name) {}

  /** Some that make up values for a schema take a pattern to match the whole value. */
  @ParameterizedTest
  @ValueSource(
      strings = {"c", "chairs", " chairs\n", "two words", "\n\nc", "", " ", "\t\n", "\u3000"})
  void not_blank_means_the_same_found_anywhere_or_matching_the_whole_value(String text) {
    String pattern =
        JsonSchemas.builder(JsonMapper.builder().build())
            .annotations(new JakartaValidationAnnotations())
            .build()
            .forReading(Named.class)
            .at("/properties/name/pattern")
            .asString();

    boolean found = !text.replaceFirst(pattern, "").equals(text);

    assertThat(found).isEqualTo(!text.isBlank());
    assertThat(text.matches(pattern)).isEqualTo(!text.isBlank());
  }
}
