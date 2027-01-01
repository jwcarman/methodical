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

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.jwcarman.methodical.BoundMethod;
import org.jwcarman.methodical.BoundParameter;
import org.jwcarman.methodical.MethodConfigurationException;
import org.jwcarman.methodical.MethodInterceptor;
import org.jwcarman.methodical.MethodInterceptorFactory;
import org.jwcarman.methodical.MethodInvocation;
import org.jwcarman.methodical.ParameterResolver;
import org.jwcarman.methodical.schema.MethodSchemas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Validates a JSON argument against the method's JSON Schema before any parameter is bound, and
 * throws {@link SchemaViolationException} listing every violation when it breaks it.
 *
 * <p>Register it with {@link
 * org.jwcarman.methodical.MethodInvoker.Builder#interceptorFactory(MethodInterceptorFactory)},
 * first: parameters are bound lazily, so an interceptor ahead of it that asks for {@link
 * MethodInvocation#resolvedParameters()} would bind them before the argument is checked. When the
 * invoker is built, it generates the schema of the parameters {@code boundBy} claimed ({@link
 * MethodSchemas#parameters(List, ParameterResolver)}, the schema the method advertises) and
 * compiles it, so a schema the validator rejects fails the build. Each call then only validates.
 *
 * <p>The JSON is read the way the JSON resolvers read it: an object by parameter name, an array by
 * parameter position (its violations then point at positions, such as {@code /1}), and {@code null}
 * as no values. The validator never fetches a remote {@code $ref}, asserts {@code format}, and
 * bounds the work a hostile argument can cause.
 *
 * <p>Give it the JSON resolver registered on the invoker. When the invoker's argument is the JSON,
 * that is the JSON resolver itself. When the argument carries the JSON among other things (a
 * request and its JSON body, say), register the JSON resolver adapted with {@link
 * ParameterResolver#from(Function)} and give it that: it reads the JSON out of each argument the
 * same way. {@link #of(MethodSchemas, ParameterResolver, Function)} is for a resolver of your own
 * that wraps a JSON resolver.
 *
 * <p>An instance holds no state of any invoker, so it may be shared by any number of builders.
 *
 * @param <A> the invokers' argument type
 */
public final class SchemaValidation<A> implements MethodInterceptorFactory<A> {

  private final MethodSchemas schemas;
  private final ParameterResolver<?> boundBy;
  private final Function<? super A, ? extends JsonNode> json;

  private SchemaValidation(
      MethodSchemas schemas,
      ParameterResolver<?> boundBy,
      Function<? super A, ? extends JsonNode> json) {
    this.schemas = Objects.requireNonNull(schemas, "schemas");
    this.boundBy = Objects.requireNonNull(boundBy, "boundBy");
    this.json = Objects.requireNonNull(json, "json");
  }

  /**
   * Creates a factory for invokers whose argument is the JSON, validating the parameters {@code
   * boundBy} claims.
   *
   * @param schemas generates the schemas, with the annotation libraries to read
   * @param boundBy the JSON resolver whose parameters the argument supplies
   * @return the factory
   */
  public static SchemaValidation<JsonNode> of(
      MethodSchemas schemas, ParameterResolver<? super JsonNode> boundBy) {
    if (boundBy instanceof ParameterResolver.Adapted<?, ?>) {
      // It reads its JSON out of the argument; validating the argument itself would check other
      // JSON than the binding reads.
      throw new IllegalArgumentException(
          "boundBy is adapted with from(...): use of(schemas, boundBy, boundBy.argument()), so"
              + " SchemaValidation reads the JSON the way the binding does");
    }
    return new SchemaValidation<>(schemas, boundBy, Function.identity());
  }

  /**
   * Creates a factory for invokers whose argument carries the JSON, validating the parameters
   * {@code boundBy} claims against the JSON it reads from each argument.
   *
   * @param schemas generates the schemas, with the annotation libraries to read
   * @param boundBy the JSON resolver registered on the invoker, adapted with {@link
   *     ParameterResolver#from(Function)}
   * @param <A> the invokers' argument type
   * @return the factory
   */
  public static <A> SchemaValidation<A> of(
      MethodSchemas schemas, ParameterResolver.Adapted<A, ? extends JsonNode> boundBy) {
    Objects.requireNonNull(boundBy, "boundBy");
    return new SchemaValidation<>(schemas, boundBy, boundBy.argument());
  }

  /**
   * Creates a factory for invokers whose argument carries the JSON and whose resolver is your own,
   * validating the parameters {@code boundBy} claims against the JSON {@code json} reads from each
   * argument. With a JSON resolver adapted by {@link ParameterResolver#from(Function)}, use {@link
   * #of(MethodSchemas, ParameterResolver.Adapted)} instead.
   *
   * @param schemas generates the schemas, with the annotation libraries to read
   * @param boundBy the resolver registered on the invoker that binds parameters from the JSON (the
   *     wrapper, when the invoker's resolver wraps a JSON resolver); only the parameters it claims
   *     are in the schema
   * @param json reads the JSON out of an argument; it may return {@code null} for no values, and is
   *     not called for a {@code null} argument
   * @param <A> the invokers' argument type
   * @return the factory
   */
  public static <A> SchemaValidation<A> of(
      MethodSchemas schemas,
      ParameterResolver<?> boundBy,
      Function<? super A, ? extends JsonNode> json) {
    return new SchemaValidation<>(schemas, boundBy, json);
  }

  /**
   * Generates and compiles the schema of {@code method}'s parameters.
   *
   * @throws MethodConfigurationException when the validator rejects the schema (a {@code pattern}
   *     the JDK cannot compile, say), or when {@code boundBy} is not the resolver registered on the
   *     invoker but another over the same resolver
   */
  @Override
  public MethodInterceptor<A> create(BoundMethod method) {
    String name =
        method.method().getDeclaringClass().getSimpleName() + "." + method.method().getName();
    requireRegistered(method, name);
    SchemaValidator compiled;
    try {
      compiled = SchemaValidator.compile(schemas.parameters(method.parameters(), boundBy));
    } catch (IllegalArgumentException e) {
      throw new MethodConfigurationException(
          method.method(), "Cannot validate arguments of " + name + ": " + e.getMessage(), e);
    }
    // Only the positions of the parameters the schema describes: it may forbid any other name, and
    // an array has to fill the positions other resolvers supply.
    Map<String, Integer> positions = new HashMap<>();
    for (BoundParameter parameter : method.parameters()) {
      if (parameter.boundBy(boundBy)) {
        positions.put(parameter.info().name(), parameter.info().index());
      }
    }
    return new Validating<>(method.method(), name, compiled, Map.copyOf(positions), json);
  }

  /**
   * Refuses a {@code boundBy} that claims no parameter while a resolver over the same underlying
   * resolver claimed one: another {@code from(...)} of it, or the resolver it adapts. The schema
   * would describe nothing, and every argument would pass.
   */
  private void requireRegistered(BoundMethod method, String name) {
    List<BoundParameter> parameters = method.parameters();
    if (parameters.stream().anyMatch(parameter -> parameter.boundBy(boundBy))) {
      return;
    }
    ParameterResolver<?> underlying = underlying(boundBy);
    if (parameters.stream().anyMatch(parameter -> underlying(parameter.resolver()) == underlying)) {
      throw new MethodConfigurationException(
          method.method(),
          "Cannot validate arguments of "
              + name
              + ": boundBy is not the resolver registered on the invoker but another over the same"
              + " resolver; give SchemaValidation the very instance registered");
    }
  }

  /** The resolver {@code resolver} adapts, through any number of {@code from(...)}s. */
  private static ParameterResolver<?> underlying(ParameterResolver<?> resolver) {
    ParameterResolver<?> current = resolver;
    while (current instanceof ParameterResolver.Adapted<?, ?> adapted) {
      current = adapted.resolver();
    }
    return current;
  }

  @Override
  public String toString() {
    return "Validates JSON arguments against their method's JSON Schema";
  }

  /** The interceptor of one invoker: its compiled schema and parameter positions. */
  private static final class Validating<A> implements MethodInterceptor<A> {

    private final Method method;
    private final String name;
    private final SchemaValidator schema;
    private final Map<String, Integer> positions;
    private final Function<? super A, ? extends JsonNode> json;

    Validating(
        Method method,
        String name,
        SchemaValidator schema,
        Map<String, Integer> positions,
        Function<? super A, ? extends JsonNode> json) {
      this.method = method;
      this.name = name;
      this.schema = schema;
      this.positions = positions;
      this.json = json;
    }

    @Override
    public Object intercept(MethodInvocation<? extends A> invocation) {
      A argument = invocation.argument();
      List<SchemaViolation> violations = validate(argument == null ? null : json.apply(argument));
      if (!violations.isEmpty()) {
        throw new SchemaViolationException(method, violations);
      }
      return invocation.proceed();
    }

    private List<SchemaViolation> validate(JsonNode argument) {
      if (argument == null || argument.isNull() || argument.isMissingNode()) {
        return schema.validate(JsonNodeFactory.instance.objectNode());
      }
      if (!argument.isArray()) {
        return schema.validate(argument);
      }
      ObjectNode byName = JsonNodeFactory.instance.objectNode();
      Map<String, String> pointers = new HashMap<>();
      positions.forEach((parameter, index) -> {
        if (index < argument.size()) {
          byName.set(parameter, argument.get(index));
        }
        pointers.put("/" + escape(parameter), "/" + index);
      });
      return schema.validate(byName).stream()
          .map(violation -> positional(violation, pointers))
          .toList();
    }

    /** {@code violation}, pointing at the parameter's position rather than its name. */
    private static SchemaViolation positional(
        SchemaViolation violation, Map<String, String> pointers) {
      String pointer = violation.pointer();
      for (Map.Entry<String, String> named : pointers.entrySet()) {
        String head = named.getKey();
        if (pointer.equals(head) || pointer.startsWith(head + "/")) {
          return new SchemaViolation(
              named.getValue() + pointer.substring(head.length()), violation.message());
        }
      }
      return violation;
    }

    /** Escapes a property name as a JSON Pointer token (RFC 6901). */
    private static String escape(String token) {
      return token.replace("~", "~0").replace("/", "~1");
    }

    @Override
    public String toString() {
      return "Validates the JSON argument of " + name + " against its JSON Schema";
    }
  }
}
