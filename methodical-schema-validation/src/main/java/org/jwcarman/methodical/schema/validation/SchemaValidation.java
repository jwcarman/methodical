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
import org.jwcarman.methodical.BoundMethod;
import org.jwcarman.methodical.BoundParameter;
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
 * <p>The argument is read the way the JSON resolvers read it: an object by parameter name, an array
 * by parameter position (its violations then point at positions, such as {@code /1}), and a {@code
 * null} argument as one with no values. The validator never fetches a remote {@code $ref}, asserts
 * {@code format}, and bounds the work a hostile argument can cause.
 *
 * <p>An instance holds no state of any invoker, so it may be shared by any number of builders.
 */
public final class SchemaValidation implements MethodInterceptorFactory<JsonNode> {

  private final MethodSchemas schemas;
  private final ParameterResolver<?> boundBy;

  /**
   * Creates a factory validating the parameters {@code boundBy} claims.
   *
   * @param schemas generates the schemas, with the annotation libraries to read
   * @param boundBy the JSON resolver whose parameters the argument supplies
   */
  public SchemaValidation(MethodSchemas schemas, ParameterResolver<?> boundBy) {
    this.schemas = Objects.requireNonNull(schemas, "schemas");
    this.boundBy = Objects.requireNonNull(boundBy, "boundBy");
  }

  /**
   * Generates and compiles the schema of {@code method}'s parameters.
   *
   * @throws IllegalStateException naming the method, when the validator rejects the schema (a
   *     {@code pattern} the JDK cannot compile, say)
   */
  @Override
  public MethodInterceptor<JsonNode> create(BoundMethod method) {
    String name =
        method.method().getDeclaringClass().getSimpleName() + "." + method.method().getName();
    CompiledSchema compiled;
    try {
      compiled = CompiledSchema.compile(schemas.parameters(method.parameters(), boundBy));
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException(
          "Cannot validate arguments of " + name + ": " + e.getMessage(), e);
    }
    // Every parameter's position: one the schema does not describe is an extra property, which
    // the schema allows, so mapping it changes nothing.
    Map<String, Integer> positions = new HashMap<>();
    for (BoundParameter parameter : method.parameters()) {
      positions.put(parameter.info().name(), parameter.info().index());
    }
    return new Validating(method.method(), name, compiled, Map.copyOf(positions));
  }

  @Override
  public String toString() {
    return "Validates JSON arguments against their method's JSON Schema";
  }

  /** The interceptor of one invoker: its compiled schema and parameter positions. */
  private static final class Validating implements MethodInterceptor<JsonNode> {

    private final Method method;
    private final String name;
    private final CompiledSchema schema;
    private final Map<String, Integer> positions;

    Validating(Method method, String name, CompiledSchema schema, Map<String, Integer> positions) {
      this.method = method;
      this.name = name;
      this.schema = schema;
      this.positions = positions;
    }

    @Override
    public Object intercept(MethodInvocation<? extends JsonNode> invocation) {
      List<SchemaViolation> violations = validate(invocation.argument());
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
