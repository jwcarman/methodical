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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import jakarta.validation.constraints.Pattern;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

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
}
