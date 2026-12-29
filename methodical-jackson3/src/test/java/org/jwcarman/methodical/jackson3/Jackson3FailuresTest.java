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
package org.jwcarman.methodical.jackson3;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.ParameterResolutionException;
import org.jwcarman.methodical.ParameterResolutionException.Reason;
import org.jwcarman.methodical.ParameterResolver;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** How binding failures read when the Jackson 3 resolver binds through an invoker. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class Jackson3FailuresTest {

  /** An envelope carrying the JSON among other things, as a tool call does. */
  record Call(String id, JsonNode arguments) {}

  public static class Tools {
    public String count(int n) {
      return "n=" + n;
    }

    public String label(String text) {
      return "text=" + text;
    }

    public String at(LocalDateTime when) {
      return "at=" + when;
    }

    public String maybe(@Nullable LocalDateTime when) {
      return "maybe=" + when;
    }

    public String optional(Optional<LocalDateTime> when) {
      return "optional=" + when.map(Object::toString).orElse("none");
    }
  }

  private final ObjectMapper mapper = new ObjectMapper();
  private final ParameterResolver<Call> json =
      new Jackson3ParameterResolver(mapper).from(Call::arguments);

  private MethodInvoker<Call> invoker(String name, Class<?> type) throws Exception {
    Method method = Tools.class.getMethod(name, type);
    return MethodInvoker.builder(method, new Tools(), Call.class)
        .resolver(json)
        .requireValues()
        .build();
  }

  private ParameterResolutionException failure(String name, Class<?> type, String arguments)
      throws Exception {
    MethodInvoker<Call> invoker = invoker(name, type);
    Call call = new Call("1", mapper.readTree(arguments));
    return catchThrowableOfType(ParameterResolutionException.class, () -> invoker.invoke(call));
  }

  @Test
  void a_value_of_the_wrong_json_type_says_what_was_expected() throws Exception {
    ParameterResolutionException e = failure("count", int.class, "{\"n\":\"three\"}");

    assertThat(e)
        .hasMessage("Invalid value for argument 'n': expected integer")
        .hasCauseInstanceOf(JacksonException.class)
        .satisfies(
            f -> assertThat(f.reason()).isEqualTo(Reason.INVALID),
            f -> assertThat(f.expected()).contains("integer"));
  }

  @Test
  void a_value_of_the_right_json_type_that_cannot_be_read_names_no_expectation() throws Exception {
    ParameterResolutionException e = failure("count", int.class, "{\"n\":99999999999}");

    assertThat(e.reason()).isEqualTo(Reason.INVALID);
    assertThat(e.expected()).isEmpty();
    assertThat(e).hasMessage("Invalid value for argument 'n'");
  }

  @Test
  void a_text_that_is_not_a_date_names_no_expectation() throws Exception {
    ParameterResolutionException e = failure("at", LocalDateTime.class, "{\"when\":\"soon\"}");

    assertThat(e.expected()).isEmpty();
    assertThat(e).hasMessage("Invalid value for argument 'when'");
  }

  @Test
  void the_message_never_quotes_the_value_sent() throws Exception {
    ParameterResolutionException e = failure("label", String.class, "{\"text\":[\"secret\"]}");

    assertThat(e.expected()).contains("string");
    assertThat(e.getMessage()).doesNotContain("secret");
    assertThat(e.getCause().getMessage()).contains("String");
  }

  @Test
  void the_failure_names_the_method_the_parameter_and_the_registered_resolver() throws Exception {
    ParameterResolutionException e = failure("count", int.class, "{\"n\":\"three\"}");

    assertThat(e.method()).contains(Tools.class.getMethod("count", int.class));
    assertThat(e.parameter()).get().extracting(p -> p.name()).isEqualTo("n");
    assertThat(e.resolver()).get().isSameAs(json);
  }

  @Test
  void a_missing_required_value_is_missing() throws Exception {
    ParameterResolutionException e = failure("at", LocalDateTime.class, "{}");

    assertThat(e.reason()).isEqualTo(Reason.MISSING);
    assertThat(e).hasMessage("No value for argument 'when'");
  }

  @Test
  void json_null_for_a_required_value_is_null() throws Exception {
    ParameterResolutionException e = failure("at", LocalDateTime.class, "{\"when\":null}");

    assertThat(e.reason()).isEqualTo(Reason.NULL);
    assertThat(e).hasMessage("Argument 'when' requires a value");
  }

  @Test
  void an_empty_text_for_a_required_date_is_null() throws Exception {
    ParameterResolutionException e = failure("at", LocalDateTime.class, "{\"when\":\"\"}");

    assertThat(e.reason()).isEqualTo(Reason.NULL);
  }

  @Test
  void an_empty_text_for_a_nullable_date_is_null() throws Exception {
    MethodInvoker<Call> invoker = invoker("maybe", LocalDateTime.class);

    assertThat(invoker.invoke(new Call("1", mapper.readTree("{\"when\":\"\"}"))))
        .isEqualTo("maybe=null");
  }

  @Test
  void an_empty_text_for_an_optional_date_is_empty() throws Exception {
    MethodInvoker<Call> invoker = invoker("optional", Optional.class);

    assertThat(invoker.invoke(new Call("1", mapper.readTree("{\"when\":\"\"}"))))
        .isEqualTo("optional=none");
  }
}
