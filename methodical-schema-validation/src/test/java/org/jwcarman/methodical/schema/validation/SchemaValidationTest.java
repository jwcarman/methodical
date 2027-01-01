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

import com.github.victools.jsonschema.generator.Option;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodConfigurationException;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.ParameterResolver;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.methodical.schema.AnnotationLibrary;
import org.jwcarman.methodical.schema.JakartaValidationAnnotations;
import org.jwcarman.methodical.schema.JsonSchemas;
import org.jwcarman.methodical.schema.MethodSchemas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SchemaValidationTest {

  public record Guest(@NotBlank String name, @Email String email) {}

  public static class Bookings {
    final AtomicInteger calls = new AtomicInteger();

    public String book(
        Guest guest, @Min(1) @Max(14) int nights, @Nullable String note, String requestId) {
      calls.incrementAndGet();
      return guest.name() + " for " + nights + " (" + note + ", " + requestId + ")";
    }

    public int tag(List<String> tags) {
      return tags.size();
    }

    public String code(String code) {
      return code;
    }
  }

  private final JsonMapper mapper = JsonMapper.builder().build();
  private final Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
  private final ParameterResolver<JsonNode> requestIds =
      info -> "requestId".equals(info.name()) ? Optional.of(argument -> "req-1") : Optional.empty();
  private final MethodSchemas schemas =
      MethodSchemas.create(
          JsonSchemas.builder(mapper).annotations(new JakartaValidationAnnotations()).build());
  private final Bookings bookings = new Bookings();

  private MethodInvoker<JsonNode> invoker(
      String name, Class<?>[] types, SchemaValidation<JsonNode> interceptor) throws Exception {
    Method method = Bookings.class.getMethod(name, types);
    return MethodInvoker.builder(method, bookings, JsonNode.class)
        .resolver(requestIds)
        .resolver(json)
        .requireValues()
        .interceptorFactory(interceptor)
        .build();
  }

  private MethodInvoker<JsonNode> book() throws Exception {
    return book(SchemaValidation.of(schemas, json));
  }

  private MethodInvoker<JsonNode> book(SchemaValidation<JsonNode> interceptor) throws Exception {
    return invoker(
        "book", new Class<?>[] {Guest.class, int.class, String.class, String.class}, interceptor);
  }

  private JsonNode tree(String text) {
    return mapper.readTree(text);
  }

  private List<String> pointers(MethodInvoker<JsonNode> invoker, JsonNode argument) {
    assertThatThrownBy(() -> invoker.invoke(argument))
        .isInstanceOf(SchemaViolationException.class)
        .hasMessageStartingWith("Argument of Bookings.");
    try {
      invoker.invoke(argument);
    } catch (SchemaViolationException e) {
      return e.violations().stream().map(SchemaViolation::pointer).toList();
    }
    throw new AssertionError("unreachable");
  }

  @Test
  void a_valid_argument_reaches_the_method() throws Exception {
    Object result =
        book()
            .invoke(
                tree(
                    "{\"guest\": {\"name\": \"Ann\", \"email\": \"ann@example.com\"},"
                        + " \"nights\": 3}"));

    assertThat(result).isEqualTo("Ann for 3 (null, req-1)");
  }

  @Test
  void a_wrong_type_is_refused_before_binding() throws Exception {
    MethodInvoker<JsonNode> invoker = book();

    assertThat(pointers(invoker, tree("{\"guest\": {\"name\": \"Ann\"}, \"nights\": \"three\"}")))
        .containsExactly("/nights");
    assertThat(bookings.calls).hasValue(0);
  }

  @Test
  void bounds_and_field_constraints_are_enforced() throws Exception {
    assertThat(
            pointers(
                book(),
                tree("{\"guest\": {\"name\": \" \", \"email\": \"nope\"}, \"nights\": 20}")))
        .containsExactlyInAnyOrder("/guest/name", "/guest/email", "/nights");
  }

  @Test
  void required_parameters_are_named() throws Exception {
    assertThat(pointers(book(), tree("{\"note\": \"hi\"}")))
        .containsExactlyInAnyOrder("/guest", "/nights");
  }

  @Test
  void a_null_argument_has_no_values() throws Exception {
    MethodInvoker<JsonNode> invoker = book();

    assertThat(pointers(invoker, null)).containsExactlyInAnyOrder("/guest", "/nights");
    assertThat(pointers(invoker, tree("null"))).containsExactlyInAnyOrder("/guest", "/nights");
    assertThat(pointers(invoker, mapper.missingNode()))
        .containsExactlyInAnyOrder("/guest", "/nights");
  }

  @Test
  void a_nullable_parameter_admits_null() throws Exception {
    Object result =
        book().invoke(tree("{\"guest\": {\"name\": \"Ann\"}, \"nights\": 1, \"note\": null}"));

    assertThat(result).isEqualTo("Ann for 1 (null, req-1)");
  }

  @Test
  void a_parameter_another_resolver_supplies_is_not_checked() throws Exception {
    Object result =
        book().invoke(tree("{\"guest\": {\"name\": \"Ann\"}, \"nights\": 2, \"requestId\": 7}"));

    assertThat(result).isEqualTo("Ann for 2 (null, req-1)");
  }

  /** Schemas that list every name allowed. */
  private MethodSchemas closed() {
    return MethodSchemas.create(
        JsonSchemas.builder(mapper)
            .configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
            .build());
  }

  @Test
  void a_name_the_schema_does_not_list_is_refused_when_other_names_are_forbidden()
      throws Exception {
    MethodInvoker<JsonNode> invoker = book(SchemaValidation.of(closed(), json));

    assertThat(invoker.invoke(tree("{\"guest\": {\"name\": \"Ann\"}, \"nights\": 2}")))
        .isEqualTo("Ann for 2 (null, req-1)");
    assertThat(
            pointers(
                invoker,
                tree("{\"guest\": {\"name\": \"Ann\", \"age\": 7}, \"nights\": 2, \"nihgts\": 3}")))
        .containsExactlyInAnyOrder("/guest/age", "/nihgts");
    assertThat(
            pointers(
                invoker,
                tree("{\"guest\": {\"name\": \"Ann\"}, \"nights\": 2, \"requestId\": \"mine\"}")))
        .containsExactly("/requestId");
  }

  @Test
  void a_position_another_resolver_supplies_is_not_checked_when_other_names_are_forbidden()
      throws Exception {
    MethodInvoker<JsonNode> invoker = book(SchemaValidation.of(closed(), json));

    assertThat(invoker.invoke(tree("[{\"name\": \"Ann\"}, 3, \"hi\", null]")))
        .isEqualTo("Ann for 3 (hi, req-1)");
    assertThat(pointers(invoker, tree("[{\"name\": \"Ann\"}, \"three\", \"hi\", null]")))
        .containsExactly("/1");
  }

  @Test
  void a_scalar_argument_is_refused_at_the_root() throws Exception {
    assertThat(pointers(book(), tree("\"hello\""))).containsExactly("");
  }

  @Test
  void a_positional_argument_points_at_positions() throws Exception {
    MethodInvoker<JsonNode> invoker = book();

    assertThat(invoker.invoke(tree("[{\"name\": \"Ann\"}, 3, \"hi\"]")))
        .isEqualTo("Ann for 3 (hi, req-1)");
    assertThat(pointers(invoker, tree("[{\"name\": \" \"}, 20]")))
        .containsExactlyInAnyOrder("/0/name", "/1");
    assertThat(pointers(invoker, tree("[]"))).containsExactlyInAnyOrder("/0", "/1");
    assertThatThrownBy(() -> invoker.invoke(tree("[{\"name\": \"Ann\"}]")))
        .isInstanceOfSatisfying(
            SchemaViolationException.class,
            e ->
                assertThat(e.violations())
                    .containsExactly(
                        new SchemaViolation("/1", "required property 'nights' not found")));
  }

  @Test
  void a_positional_root_violation_keeps_its_pointer() throws Exception {
    MethodInvoker<JsonNode> invoker =
        invoker("tag", new Class<?>[] {List.class}, SchemaValidation.of(schemas, json));
    ArrayNode tags = mapper.createArrayNode();
    for (int i = 0; i <= SchemaValidator.MAX_ERRORS; i++) {
      tags.add(i);
    }
    ArrayNode argument = mapper.createArrayNode();
    argument.add(tags);

    assertThat(pointers(invoker, argument)).startsWith("", "/0/0");
  }

  @Test
  void a_parameter_name_is_escaped_in_positional_pointers() throws Exception {
    Method code = Bookings.class.getMethod("code", String.class);
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(code, bookings, JsonNode.class)
            .nameResolver(parameter -> Optional.of("a/b~c"))
            .resolver(json)
            .requireValues()
            .interceptorFactory(SchemaValidation.of(schemas, json))
            .build();

    assertThat(pointers(invoker, tree("[]"))).containsExactly("/0");
    assertThat(pointers(invoker, tree("{}"))).containsExactly("/a~1b~0c");
  }

  @Test
  void the_schema_is_generated_once_per_invoker_when_it_is_built() throws Exception {
    AtomicInteger applied = new AtomicInteger();
    MethodSchemas counting =
        MethodSchemas.create(
            JsonSchemas.builder(mapper).annotations(counting(applied, null)).build());
    SchemaValidation<JsonNode> interceptor = SchemaValidation.of(counting, json);
    MethodInvoker<JsonNode> booking = book(interceptor);
    MethodInvoker<JsonNode> code = invoker("code", new Class<?>[] {String.class}, interceptor);
    assertThat(applied).hasValue(4);
    JsonNode argument = tree("{\"guest\": {\"name\": \"Ann\"}, \"nights\": 3, \"code\": \"x\"}");

    booking.invoke(argument);
    booking.invoke(argument);
    code.invoke(argument);
    code.invoke(argument);

    assertThat(applied).hasValue(4);
  }

  @Test
  void a_schema_the_validator_rejects_fails_the_build_naming_the_method() {
    MethodSchemas broken =
        MethodSchemas.create(
            JsonSchemas.builder(mapper).annotations(counting(new AtomicInteger(), "[a-")).build());
    SchemaValidation<JsonNode> validation = SchemaValidation.of(broken, json);
    Class<?>[] types = {String.class};

    assertThatThrownBy(() -> invoker("code", types, validation))
        .isInstanceOf(MethodConfigurationException.class)
        .hasMessageStartingWith("Cannot validate arguments of Bookings.code: ")
        .hasMessageContaining("[a-");
  }

  @Test
  void the_factory_and_each_bound_interceptor_say_what_they_do() throws Exception {
    SchemaValidation<JsonNode> validation = SchemaValidation.of(schemas, json);
    MethodInvoker<JsonNode> invoker = book(validation);

    assertThat(validation)
        .hasToString("Validates JSON arguments against their method's JSON Schema");
    assertThat(invoker.describe().interceptors())
        .containsExactly("Validates the JSON argument of Bookings.book against its JSON Schema");
  }

  /** An argument that carries the JSON among other things, as a framework's request does. */
  public record Call(String requestId, JsonNode arguments) {}

  /** The JSON resolver, reading the JSON a call carries. */
  private final ParameterResolver.Adapted<Call, JsonNode> arguments = json.from(Call::arguments);

  /** A framework's own resolver wrapping the JSON resolver, as Varve's does. */
  private final ParameterResolver<Call> wrapper =
      info -> json.bind(info).map(binding -> call -> binding.resolve(call.arguments()));

  private MethodInvoker<Call> carried(
      ParameterResolver<Call> resolver, SchemaValidation<Call> validation) throws Exception {
    Method code = Bookings.class.getMethod("code", String.class);
    return MethodInvoker.builder(code, bookings, Call.class)
        .resolver(resolver)
        .requireValues()
        .interceptorFactory(validation)
        .build();
  }

  @Test
  void validates_the_json_an_argument_carries() throws Exception {
    MethodInvoker<Call> invoker = carried(arguments, SchemaValidation.of(schemas, arguments));

    assertThat(invoker.invoke(new Call("req-1", tree("{\"code\": \"x\"}")))).isEqualTo("x");
    assertThatThrownBy(() -> invoker.invoke(new Call("req-1", tree("{\"code\": 7}"))))
        .isInstanceOfSatisfying(
            SchemaViolationException.class,
            e ->
                assertThat(e.violations())
                    .extracting(SchemaViolation::pointer)
                    .containsExactly("/code"));
    assertThatThrownBy(() -> invoker.invoke(new Call("req-1", tree("[]"))))
        .isInstanceOfSatisfying(
            SchemaViolationException.class,
            e ->
                assertThat(e.violations())
                    .extracting(SchemaViolation::pointer)
                    .containsExactly("/0"));
  }

  @Test
  void a_null_argument_or_json_has_no_values() throws Exception {
    MethodInvoker<Call> invoker = carried(arguments, SchemaValidation.of(schemas, arguments));

    assertThatThrownBy(() -> invoker.invoke(null))
        .isInstanceOfSatisfying(
            SchemaViolationException.class,
            e ->
                assertThat(e.violations())
                    .extracting(SchemaViolation::message)
                    .containsExactly("required property 'code' not found"));
    assertThatThrownBy(() -> invoker.invoke(new Call("req-1", null)))
        .isInstanceOfSatisfying(
            SchemaViolationException.class,
            e ->
                assertThat(e.violations())
                    .extracting(SchemaViolation::message)
                    .containsExactly("required property 'code' not found"));
  }

  @Test
  void validates_through_a_resolver_of_your_own_given_how_to_read_the_json() throws Exception {
    MethodInvoker<Call> invoker =
        carried(wrapper, SchemaValidation.of(schemas, wrapper, Call::arguments));

    assertThat(invoker.invoke(new Call("req-1", tree("{\"code\": \"x\"}")))).isEqualTo("x");
    assertThatThrownBy(() -> invoker.invoke(new Call("req-1", tree("{}"))))
        .isInstanceOf(SchemaViolationException.class);
  }

  @Test
  void another_from_of_the_same_resolver_fails_the_build() {
    var validation = SchemaValidation.of(schemas, json.from(Call::arguments));

    assertThatThrownBy(() -> carried(arguments, validation))
        .isInstanceOf(MethodConfigurationException.class)
        .hasMessageStartingWith("Cannot validate arguments of Bookings.code: boundBy is not");
  }

  @Test
  void the_resolver_an_adapted_one_wraps_fails_the_build() throws Exception {
    Method code = Bookings.class.getMethod("code", String.class);
    var builder =
        MethodInvoker.builder(code, bookings, JsonNode.class)
            .resolver(json.from((JsonNode envelope) -> envelope.get("params")))
            .interceptorFactory(SchemaValidation.of(schemas, json));

    assertThatThrownBy(builder::build)
        .isInstanceOf(MethodConfigurationException.class)
        .hasMessageContaining("boundBy is not the resolver registered");
  }

  @Test
  void a_resolver_claiming_nothing_validates_an_empty_schema() throws Exception {
    MethodInvoker<Call> invoker = carried(wrapper, SchemaValidation.of(schemas, arguments));

    assertThat(invoker.invoke(new Call("req-1", tree("{\"code\": \"x\"}")))).isEqualTo("x");
  }

  @Test
  void an_adapted_resolver_over_json_reads_its_own_json() throws Exception {
    Method code = Bookings.class.getMethod("code", String.class);
    ParameterResolver.Adapted<JsonNode, JsonNode> params =
        json.from(envelope -> envelope.get("params"));
    MethodInvoker<JsonNode> invoker =
        MethodInvoker.builder(code, bookings, JsonNode.class)
            .resolver(params)
            .requireValues()
            .interceptorFactory(SchemaValidation.of(schemas, params, params.argument()))
            .build();

    assertThat(invoker.invoke(tree("{\"params\": {\"code\": \"x\"}}"))).isEqualTo("x");
    assertThatThrownBy(() -> invoker.invoke(tree("{\"params\": {}, \"code\": \"x\"}")))
        .isInstanceOf(SchemaViolationException.class);
  }

  @Test
  void an_adapted_resolver_given_as_a_plain_one_is_refused() {
    ParameterResolver<JsonNode> params = json.from(envelope -> envelope.get("params"));

    assertThatThrownBy(() -> SchemaValidation.of(schemas, params))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageStartingWith("boundBy is adapted with from(...)");
  }

  @Test
  void the_exception_names_the_method_that_threw() throws Exception {
    MethodInvoker<JsonNode> invoker =
        invoker("code", new Class<?>[] {String.class}, SchemaValidation.of(schemas, json));

    assertThatThrownBy(() -> invoker.invoke(tree("{}")))
        .isInstanceOfSatisfying(
            SchemaViolationException.class,
            e -> assertThat(e.method()).isEqualTo(invoker.method()));
  }

  @Test
  void requires_schemas_and_a_resolver() {
    assertThatThrownBy(() -> SchemaValidation.of(null, json))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("schemas");
    assertThatThrownBy(() -> SchemaValidation.of(schemas, (ParameterResolver<JsonNode>) null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("boundBy");
    assertThatThrownBy(
            () -> SchemaValidation.of(schemas, (ParameterResolver.Adapted<Call, JsonNode>) null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("boundBy");
    assertThatThrownBy(() -> SchemaValidation.<Call>of(schemas, wrapper, null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("json");
  }

  /** Counts the method parameters it describes; writes {@code pattern} on each when given. */
  private static AnnotationLibrary counting(AtomicInteger applied, String pattern) {
    return (element, schema) -> {
      if (element instanceof Parameter parameter
          && parameter.getDeclaringExecutable() instanceof Method) {
        applied.incrementAndGet();
      }
      if (pattern != null) {
        schema.put("pattern", pattern);
      }
    };
  }
}
