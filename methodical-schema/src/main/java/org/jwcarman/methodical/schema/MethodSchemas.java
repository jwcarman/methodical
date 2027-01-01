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

import com.github.victools.jsonschema.generator.SchemaBuilder;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.jwcarman.methodical.BoundParameter;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.ParameterResolver;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Generates JSON Schemas (draft 2020-12) for a built {@link MethodInvoker}: an object schema of the
 * parameters a given resolver binds, and a schema of the return type. Shared types are described
 * once, under {@code $defs}.
 *
 * <p>The schemas agree with binding because they are read from the invoker itself: each parameter's
 * name is the one the invoker resolves it by (a {@link
 * org.jwcarman.methodical.ParameterNameResolver ParameterNameResolver}, {@link
 * org.jwcarman.methodical.Named @Named}, or the Java name), its type is resolved against the target
 * class, and it is {@code required} when the invoker requires it. Build this from the same {@link
 * ObjectMapper} your JSON resolver binds with, so the members of the types described carry the
 * names that mapper reads them by.
 *
 * <pre>{@code
 * Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
 * MethodInvoker<JsonNode> invoker =
 *     MethodInvoker.builder(method, target, JsonNode.class).resolver(json).requireValues().build();
 *
 * MethodSchemas schemas = MethodSchemas.create(mapper);
 * ObjectNode input = schemas.parameters(invoker, json);
 * Optional<ObjectNode> output = schemas.returns(invoker);
 * }</pre>
 *
 * <p><b>Parameters.</b> Only the parameters {@code boundBy} claimed are described, so a parameter
 * another resolver supplies (an idempotency key, say) or one annotated with {@link
 * org.jwcarman.methodical.Argument @Argument} is left out. A parameter is {@code required} when the
 * invoker requires a value for it (see {@link MethodInvoker.Builder#requireValues()}), or when it
 * is required by a registered {@link AnnotationLibrary} (as Jakarta's {@code @NotNull} is, which
 * methodical-jakarta-validation enforces). An {@code Optional} parameter is described as the value
 * inside. A {@link BoundParameter#nullable() nullable} parameter also admits {@code null}.
 *
 * <p><b>Types.</b> {@link JsonSchemas} describes the types of the parameters and the result, and
 * holds the rules for all of them: the annotation libraries registered, which properties are
 * required, and victools' settings. A library's annotations add keywords on parameters and results
 * too. To change any of them, build one and pass it here:
 *
 * <pre>{@code
 * MethodSchemas schemas =
 *     MethodSchemas.create(
 *         JsonSchemas.builder(mapper).annotations(new JakartaValidationAnnotations()).build());
 * }</pre>
 *
 * <p>With victools' {@code FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT} set by {@link
 * JsonSchemas.Builder#configure}, the schema of the parameters allows no other names either.
 *
 * <p><b>Return type.</b> The method's return type, resolved against the target class, is passed
 * through the {@link Builder#returnType return type mapper} (by default it is left as it is), and
 * the result is described. A mapper returns {@code void} to say there is nothing to describe, as
 * for a method returning text or a wrapper the caller unwraps itself.
 *
 * <p>A result is described as the mapper writes it, and a parameter as the mapper reads it, so one
 * type can have a different schema in each: a property written by another name, or in one direction
 * only, or left out by {@code @JsonInclude} when it is empty.
 *
 * <p>Instances are immutable and safe to share.
 */
public final class MethodSchemas {

  private final JsonSchemas schemas;
  private final UnaryOperator<TypeRef<?>> returnType;

  private MethodSchemas(Builder builder) {
    this.schemas = builder.schemas;
    this.returnType = builder.returnType;
  }

  /**
   * Creates method schemas with the defaults, as {@code create(JsonSchemas.create(mapper))}.
   *
   * @param mapper the mapper your JSON resolver binds with
   * @return the schemas
   */
  public static MethodSchemas create(ObjectMapper mapper) {
    return create(JsonSchemas.create(mapper));
  }

  /**
   * Creates method schemas that describe types as {@code schemas} does.
   *
   * @param schemas describes the types, built with the mapper your JSON resolver binds with
   * @return the schemas
   */
  public static MethodSchemas create(JsonSchemas schemas) {
    return builder(schemas).build();
  }

  /**
   * Starts building {@code MethodSchemas} that describe types as {@code schemas} does.
   *
   * @param schemas describes the types, built with the mapper your JSON resolver binds with
   * @return a builder
   */
  public static Builder builder(JsonSchemas schemas) {
    return new Builder(schemas);
  }

  /**
   * The mapper these schemas were built with. Schemas name parameters and properties the way this
   * mapper reads them, so a JSON resolver should bind with the same one.
   *
   * @return the mapper
   */
  public ObjectMapper mapper() {
    return schemas.mapper();
  }

  /**
   * The object schema of the parameters {@code boundBy} claimed on {@code invoker}, in declaration
   * order, with {@code required} and {@code $defs} when there are any.
   *
   * @param invoker an invoker built by {@link MethodInvoker#builder}
   * @param boundBy the resolver whose parameters to describe: the very instance registered with the
   *     invoker's builder
   * @return the schema
   * @throws UnsupportedOperationException if {@code invoker} was not built by {@link
   *     MethodInvoker#builder}
   */
  public ObjectNode parameters(MethodInvoker<?> invoker, ParameterResolver<?> boundBy) {
    Objects.requireNonNull(invoker, "invoker");
    return parameters(invoker.parameters(), boundBy);
  }

  /**
   * The object schema of the parameters {@code boundBy} claimed, from bound parameters such as
   * {@link MethodInvoker#parameters()} or {@link org.jwcarman.methodical.BoundMethod#parameters()}
   * report. Otherwise as {@link #parameters(MethodInvoker, ParameterResolver)}.
   *
   * @param parameters the bound parameters, in declaration order
   * @param boundBy the resolver whose parameters to describe
   * @return the schema
   */
  public ObjectNode parameters(List<BoundParameter> parameters, ParameterResolver<?> boundBy) {
    Objects.requireNonNull(parameters, "parameters");
    Objects.requireNonNull(boundBy, "boundBy");
    AnnotationLibraries annotations = schemas.annotations();
    SchemaBuilder builder = schemas.readingBuilder();
    Map<BoundParameter, ObjectNode> references = new LinkedHashMap<>();
    for (BoundParameter parameter : parameters) {
      if (parameter.boundBy(boundBy)) {
        references.put(
            parameter, builder.createSchemaReference(valueType(parameter.info().type()).type()));
      }
    }
    ObjectNode defs = builder.collectDefinitions(JsonSchemas.DEFS);
    TypeArguments annotated = schemas.readingArguments(defs);
    annotated.describeFields(defs);

    ObjectNode schema = mapper().createObjectNode();
    schema.put("type", "object");
    ObjectNode properties = schema.putObject("properties");
    ArrayNode required = mapper().createArrayNode();
    references.forEach((parameter, reference) -> {
      Parameter declared = parameter.info().parameter();
      annotated.describeFields(reference);
      describe(parameter, reference, annotated);
      boolean nullable = parameter.nullable() && !annotations.refusesNull(declared);
      ObjectNode property = nullable ? SchemaNodes.orNull(reference) : reference;
      properties.set(parameter.info().name(), property);
      if (parameter.required() || annotations.requires(declared)) {
        required.add(parameter.info().name());
      }
    });
    if (!required.isEmpty()) {
      schema.set("required", required);
    }
    if (schemas.closed()) {
      schema.put("additionalProperties", false);
    }
    return JsonSchemas.finish(schema, defs, annotated);
  }

  /** Adds the keywords of the annotations on a parameter, and on the types inside its type. */
  private static void describe(
      BoundParameter parameter, ObjectNode schema, TypeArguments annotated) {
    try {
      annotated.describe(parameter.info().parameter(), schema);
    } catch (IllegalArgumentException e) {
      throw UndescribedAnnotations.cannotDescribe("parameter '" + parameter.info().name() + "'", e);
    }
  }

  /**
   * The schema of what {@code invoker}'s method returns: its return type, resolved against the
   * target class and passed through the {@link Builder#returnType return type mapper}. It describes
   * what the mapper writes, which can differ from what it reads: see {@link MethodSchemas}. Empty
   * when the type is {@code void} or {@link Void}.
   *
   * @param invoker an invoker built by {@link MethodInvoker#builder}
   * @return the schema, or empty when there is nothing to describe
   * @throws UnsupportedOperationException if {@code invoker} was not built by {@link
   *     MethodInvoker#builder}
   */
  public Optional<ObjectNode> returns(MethodInvoker<?> invoker) {
    Objects.requireNonNull(invoker, "invoker");
    TypeRef<?> declared = TypeRef.returnType(invoker.method(), invoker.targetType());
    TypeRef<?> described =
        Objects.requireNonNull(returnType.apply(declared), "the return type mapper returned null");
    Class<?> erasure = described.erasure();
    if (erasure == void.class || erasure == Void.class) {
      return Optional.empty();
    }
    return Optional.of(
        schemas.forWriting(
            described,
            (annotated, schema) ->
                describeResult(invoker.method(), described.equals(declared), annotated, schema)));
  }

  /** Adds the keywords of the annotations on a method and inside its return type. */
  private void describeResult(
      Method method, boolean asDeclared, TypeArguments annotated, ObjectNode schema) {
    try {
      if (asDeclared) {
        annotated.describe(method, schema);
      } else {
        // The mapper has put another type in its place, so where they belong is not known.
        schemas.undescribed().in(method.getAnnotatedReturnType(), List.of(method.getAnnotations()));
      }
    } catch (IllegalArgumentException e) {
      throw UndescribedAnnotations.cannotDescribe("the result of " + method, e);
    }
  }

  /**
   * The type of the value an {@code Optional} holds, or {@code type} itself. {@code OptionalInt},
   * {@code OptionalLong} and {@code OptionalDouble} need no unwrapping: the mapper writes them as
   * the number they hold, so {@link BindingDefinitions} describes them as that.
   */
  static TypeRef<?> valueType(TypeRef<?> type) {
    if (type.erasure() == Optional.class) {
      // A wildcard argument is described as victools describes any value.
      return type.typeArgument(Optional.class, 0).orElse(TypeRef.of(Object.class));
    }
    return type;
  }

  /** Builds {@link MethodSchemas}. */
  public static final class Builder {

    private final JsonSchemas schemas;
    private UnaryOperator<TypeRef<?>> returnType = UnaryOperator.identity();

    private Builder(JsonSchemas schemas) {
      this.schemas = Objects.requireNonNull(schemas, "schemas");
    }

    /**
     * Sets the function that picks the type {@link #returns} describes, given the method's return
     * type resolved against the target class. It returns {@code void} to say there is nothing to
     * describe. Mappers chain with {@link UnaryOperator#andThen}. By default the return type is
     * described as it is.
     *
     * <pre>{@code
     * builder.returnType(type -> type.erasure() == ToolResult.class
     *     ? type.typeArgument(ToolResult.class, 0).orElse(TypeRef.of(void.class))
     *     : type);
     * }</pre>
     *
     * @param returnType the mapper
     * @return this builder
     */
    public Builder returnType(UnaryOperator<TypeRef<?>> returnType) {
      this.returnType = Objects.requireNonNull(returnType, "returnType");
      return this;
    }

    /**
     * Builds the schemas.
     *
     * @return the schemas
     */
    public MethodSchemas build() {
      return new MethodSchemas(this);
    }
  }
}
