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

import com.github.victools.jsonschema.generator.FieldScope;
import com.github.victools.jsonschema.generator.Option;
import com.github.victools.jsonschema.generator.OptionPreset;
import com.github.victools.jsonschema.generator.SchemaBuilder;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.generator.SchemaVersion;
import com.github.victools.jsonschema.module.jackson.JacksonSchemaModule;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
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
 * <p><b>Properties.</b> A property of a type described is {@code required} when the mapper refuses
 * an object without it, or when a registered {@link AnnotationLibrary} requires it. {@link
 * Builder#requireProperties()} requires the rest, unless they are optional or nullable.
 *
 * <p><b>Annotations.</b> Register an {@link AnnotationLibrary}, such as {@link
 * JakartaValidationAnnotations} or {@link OpenApiAnnotations}, with {@link Builder#annotations},
 * and its annotations add keywords on parameters, on the types inside a parameter's type (as in
 * {@code List<@Size(max = 4) String>}), and on the fields of the types described. None is
 * registered by default. Jackson's {@code @JsonProperty}, {@code @JsonIgnore}, {@code @JsonValue}
 * and the mapper's naming strategy decide the members of the types described. Anything else is
 * victools' to configure: see {@link Builder#configure}.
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

  private static final String DEFS = "$defs";

  private final ObjectMapper mapper;

  /** Describes what the mapper reads. */
  private final SchemaGenerator generator;

  /** Describes what the mapper writes. */
  private final SchemaGenerator resultGenerator;

  private final AnnotationLibraries annotations;
  private final UndescribedAnnotations undescribed;
  private final UnaryOperator<TypeRef<?>> returnType;

  private MethodSchemas(Builder builder) {
    this.mapper = builder.mapper;
    this.annotations = new AnnotationLibraries(List.copyOf(builder.annotations), mapper);
    this.undescribed = new UndescribedAnnotations(annotations, mapper);
    this.returnType = builder.returnType;
    this.generator = new SchemaGenerator(config(builder, PropertyNames.read(mapper)).build());
    this.resultGenerator =
        new SchemaGenerator(config(builder, PropertyNames.written(mapper)).build());
  }

  /**
   * Creates generator settings with the defaults.
   *
   * @param mapper the mapper your JSON resolver binds with
   * @return the schemas
   */
  public static MethodSchemas create(ObjectMapper mapper) {
    return builder(mapper).build();
  }

  /**
   * Starts building {@code MethodSchemas}.
   *
   * @param mapper the mapper your JSON resolver binds with
   * @return a builder
   */
  public static Builder builder(ObjectMapper mapper) {
    return new Builder(mapper);
  }

  /**
   * The mapper these schemas were built with. Schemas name parameters and properties the way this
   * mapper reads them, so a JSON resolver should bind with the same one.
   *
   * @return the mapper
   */
  public ObjectMapper mapper() {
    return mapper;
  }

  private SchemaGeneratorConfigBuilder config(Builder builder, PropertyNames names) {
    SchemaGeneratorConfigBuilder config =
        new SchemaGeneratorConfigBuilder(
            mapper, SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON);
    // It defines nothing. Registered first, so it is shown the types your definitions describe too.
    config
        .forTypesInGeneral()
        .withCustomDefinitionProvider((type, _) -> {
          undescribed.on(type.getErasedType());
          undescribed.inputs(type.getErasedType(), names.inputsWithoutField(type.getErasedType()));
          return null;
        });
    // Registered before the Jackson module so it wins: victools takes the first name it is given.
    config.forFields().withPropertyNameOverrideResolver(names::nameOf);
    // A field marked @Nullable admits null, as the mapper reads and writes it. Its items don't.
    config
        .forFields()
        .withNullableCheck(field ->
            !field.isFakeContainerItemScope() && names.nullable(field) ? Boolean.TRUE : null);
    config.forFields().withRequiredCheck(names::enforced);
    config
        .forFields()
        .withRequiredCheck(field -> {
          Parameter input = names.input(field);
          return input != null && annotations.requires(input);
        });
    if (builder.requireProperties) {
      config.forFields().withRequiredCheck(names::expected);
    }
    config
        .forFields()
        .withInstanceAttributeOverride(
            (node, field, _) -> TypeArguments.mark(field, names.input(field), node));
    config.with(Option.FLATTENED_OPTIONALS);
    config.with(Option.MAP_VALUES_AS_ADDITIONAL_PROPERTIES);
    annotations.libraries().forEach(library -> library.register(config));
    // No enum options: BindingDefinitions asks the mapper for every enum's values, where the
    // module's own enum definitions always say "string", even for an int @JsonValue.
    config.with(
        new JacksonSchemaModule() {
          /** The module can't tell a field ignored in one direction from one ignored in both. */
          @Override
          protected boolean shouldIgnoreField(FieldScope field) {
            return !names.used(field);
          }
        });
    builder.customizer.accept(config);
    // After your own definitions, so they win; still ahead of the generator's built-in ones.
    config
        .forTypesInGeneral()
        .withCustomDefinitionProvider(new BindingDefinitions(mapper, undescribed));
    return config;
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
    SchemaBuilder builder = generator.buildMultipleSchemaDefinitions();
    Map<BoundParameter, ObjectNode> references = new LinkedHashMap<>();
    for (BoundParameter parameter : parameters) {
      if (parameter.boundBy(boundBy)) {
        references.put(
            parameter, builder.createSchemaReference(valueType(parameter.info().type()).type()));
      }
    }
    ObjectNode defs = builder.collectDefinitions(DEFS);
    TypeArguments annotated = new TypeArguments(defs, annotations, undescribed);
    annotated.describeFields(defs);

    ObjectNode schema = mapper.createObjectNode();
    schema.put("type", "object");
    ObjectNode properties = schema.putObject("properties");
    ArrayNode required = mapper.createArrayNode();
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
    annotated.removeUnshared(schema);
    if (!defs.isEmpty()) {
      schema.set(DEFS, defs);
    }
    SchemaNodes.dropRedundantBounds(schema);
    return schema;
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
        schemaOf(
            described,
            resultGenerator,
            (annotated, schema) ->
                describeResult(invoker.method(), described.equals(declared), annotated, schema)));
  }

  /**
   * The schema of {@code type}, as the mapper reads it, as a standalone document, its shared types
   * under {@code $defs}.
   *
   * @param type the type to describe
   * @return the schema
   */
  public ObjectNode schemaOf(TypeRef<?> type) {
    Objects.requireNonNull(type, "type");
    return schemaOf(type, generator, (_, _) -> {});
  }

  /** Adds the keywords of the annotations on a method and inside its return type. */
  private void describeResult(
      Method method, boolean asDeclared, TypeArguments annotated, ObjectNode schema) {
    try {
      if (asDeclared) {
        annotated.describe(method, schema);
      } else {
        // The mapper has put another type in its place, so where they belong is not known.
        undescribed.in(method.getAnnotatedReturnType(), List.of(method.getAnnotations()));
      }
    } catch (IllegalArgumentException e) {
      throw UndescribedAnnotations.cannotDescribe("the result of " + method, e);
    }
  }

  private ObjectNode schemaOf(
      TypeRef<?> type,
      SchemaGenerator generator,
      BiConsumer<TypeArguments, ObjectNode> annotations) {
    SchemaBuilder builder = generator.buildMultipleSchemaDefinitions();
    ObjectNode schema = builder.createSchemaReference(type.type());
    ObjectNode defs = builder.collectDefinitions(DEFS);
    TypeArguments annotated = new TypeArguments(defs, this.annotations, undescribed);
    annotated.describeFields(defs);
    annotated.describeFields(schema);
    annotations.accept(annotated, schema);
    annotated.removeUnshared(schema);
    if (!defs.isEmpty()) {
      schema.set(DEFS, defs);
    }
    SchemaNodes.dropRedundantBounds(schema);
    return schema;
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

    private final ObjectMapper mapper;
    private UnaryOperator<TypeRef<?>> returnType = UnaryOperator.identity();
    private Consumer<SchemaGeneratorConfigBuilder> customizer = config -> {};
    private final List<AnnotationLibrary> annotations = new ArrayList<>();
    private boolean requireProperties;

    private Builder(ObjectMapper mapper) {
      this.mapper = Objects.requireNonNull(mapper, "mapper");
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
     * Registers an annotation library, whose annotations then add keywords on parameters and on the
     * fields of the types described. Libraries run in registration order.
     *
     * <pre>{@code
     * MethodSchemas.builder(mapper)
     *     .annotations(new JakartaValidationAnnotations())
     *     .annotations(new OpenApiAnnotations())
     *     .build();
     * }</pre>
     *
     * @param library the library
     * @return this builder
     */
    public Builder annotations(AnnotationLibrary library) {
      annotations.add(Objects.requireNonNull(library, "library"));
      return this;
    }

    /**
     * Lists every property of the types described as {@code required}, at any depth, unless it is
     * an {@code Optional} of any kind, or is marked with a {@code @Nullable} that {@link
     * org.jwcarman.methodical.Nullables Nullables} knows on its field, an accessor or its creator
     * parameter. A property the mapper doesn't read from the object is never listed, nor is one of
     * a result that the mapper leaves out for some values, as {@code @JsonInclude(NON_NULL)} has it
     * do. Without this, only a property the mapper refuses an object without, or one an {@link
     * AnnotationLibrary} requires, is listed.
     *
     * <p>This is to the properties inside a parameter's type what {@link
     * MethodInvoker.Builder#requireValues()} is to the parameters themselves, with one difference:
     * the invoker enforces that, while this only describes. To refuse a call without such a
     * property, validate its argument against the schema, as {@code SchemaValidation} in
     * methodical-schema-validation does.
     *
     * <p>A property with a default of its own, such as {@code int count = 5} in a class with
     * setters, is listed too; make it {@code @Nullable Integer} to leave it out.
     *
     * @return this builder
     */
    public Builder requireProperties() {
      this.requireProperties = true;
      return this;
    }

    /**
     * Adjusts the victools generator settings after methodical's own: add a module, set an option,
     * or register a definition provider of your own. Called twice when {@link #build()} runs: for
     * the settings that describe parameters, and for those that describe results.
     *
     * @param customizer receives the settings
     * @return this builder
     */
    public Builder configure(Consumer<SchemaGeneratorConfigBuilder> customizer) {
      this.customizer = Objects.requireNonNull(customizer, "customizer");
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
