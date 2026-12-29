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
import java.util.concurrent.ConcurrentHashMap;
import org.jwcarman.methodical.BoundParameter;
import org.jwcarman.methodical.MethodInterceptor;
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
 * <p>The schema is {@link MethodSchemas#parameters(List, ParameterResolver)} for the parameters
 * {@code boundBy} claimed, so it is the schema the method advertises. Register this interceptor
 * first: parameters are bound lazily, so an interceptor ahead of it that asks for {@link
 * MethodInvocation#resolvedParameters()} would bind them before the argument is checked.
 *
 * <p>The argument is read the way the JSON resolvers read it: an object by parameter name, an array
 * by parameter position (its violations then point at positions, such as {@code /1}), and a {@code
 * null} argument as one with no values. Each method's schema is generated and compiled on its first
 * call and kept. The validator never fetches a remote {@code $ref}, asserts {@code format}, and
 * bounds the work a hostile argument can cause.
 *
 * <p>An instance is thread-safe and may be shared by any number of invokers.
 */
public final class SchemaValidationInterceptor implements MethodInterceptor<JsonNode> {

  private final MethodSchemas schemas;
  private final ParameterResolver<?> boundBy;
  private final Map<List<BoundParameter>, Prepared> prepared = new ConcurrentHashMap<>();

  /**
   * Creates an interceptor validating the parameters {@code boundBy} claims.
   *
   * @param schemas generates the schemas, with the annotation libraries to read
   * @param boundBy the JSON resolver whose parameters the argument supplies
   */
  public SchemaValidationInterceptor(MethodSchemas schemas, ParameterResolver<?> boundBy) {
    this.schemas = Objects.requireNonNull(schemas, "schemas");
    this.boundBy = Objects.requireNonNull(boundBy, "boundBy");
  }

  @Override
  public Object intercept(MethodInvocation<? extends JsonNode> invocation) {
    Prepared schema =
        prepared.computeIfAbsent(
            invocation.parameters(), parameters -> prepare(invocation.method(), parameters));
    List<SchemaViolation> violations = schema.validate(invocation.argument());
    if (!violations.isEmpty()) {
      throw new SchemaViolationException(invocation.method(), violations);
    }
    return invocation.proceed();
  }

  private Prepared prepare(Method method, List<BoundParameter> parameters) {
    CompiledSchema compiled;
    try {
      compiled = CompiledSchema.compile(schemas.parameters(parameters, boundBy));
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException(
          "Cannot validate arguments of "
              + method.getDeclaringClass().getSimpleName()
              + "."
              + method.getName()
              + ": "
              + e.getMessage(),
          e);
    }
    // Every parameter's position: one the schema does not describe is an extra property, which
    // the schema allows, so mapping it changes nothing.
    Map<String, Integer> positions = new HashMap<>();
    for (BoundParameter parameter : parameters) {
      positions.put(parameter.info().name(), parameter.info().index());
    }
    return new Prepared(compiled, Map.copyOf(positions));
  }

  /** A method's compiled schema, and the position of each parameter it describes. */
  private record Prepared(CompiledSchema schema, Map<String, Integer> positions) {

    List<SchemaViolation> validate(JsonNode argument) {
      if (argument == null || argument.isNull() || argument.isMissingNode()) {
        return schema.validate(JsonNodeFactory.instance.objectNode());
      }
      if (!argument.isArray()) {
        return schema.validate(argument);
      }
      ObjectNode byName = JsonNodeFactory.instance.objectNode();
      Map<String, String> pointers = new HashMap<>();
      positions.forEach((name, index) -> {
        if (index < argument.size()) {
          byName.set(name, argument.get(index));
        }
        pointers.put("/" + escape(name), "/" + index);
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
  }
}
