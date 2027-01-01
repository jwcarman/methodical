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

import com.fasterxml.classmate.AnnotationInclusion;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.github.victools.jsonschema.generator.CustomPropertyDefinition;
import com.github.victools.jsonschema.generator.FieldScope;
import com.github.victools.jsonschema.generator.MemberScope;
import com.github.victools.jsonschema.generator.MethodScope;
import com.github.victools.jsonschema.generator.Option;
import com.github.victools.jsonschema.generator.OptionPreset;
import com.github.victools.jsonschema.generator.SchemaBuilder;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigPart;
import com.github.victools.jsonschema.generator.SchemaVersion;
import com.github.victools.jsonschema.module.jackson.JacksonSchemaModule;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Generates JSON Schemas (draft 2020-12) of Java types: {@link #forReading} describes the JSON the
 * mapper accepts for a type, and {@link #forWriting} the JSON it produces. Shared types are
 * described once, under {@code $defs}. To describe a method's parameters and result by the same
 * rules, give this to {@link MethodSchemas}.
 *
 * <pre>{@code
 * JsonSchemas schemas = JsonSchemas.create(mapper);
 * ObjectNode accepted = schemas.forReading(Order.class);
 * ObjectNode produced = schemas.forWriting(new TypeRef<List<Order>>() {});
 * }</pre>
 *
 * <p>Build this from the {@link ObjectMapper} that reads and writes the JSON, so the members of the
 * types described carry the names that mapper uses. The two directions can differ: a property can
 * be written by another name than it is read by, or go in one direction only, or be left out by
 * {@code @JsonInclude} when it is empty. Jackson names access from the caller's side: a property
 * marked {@code WRITE_ONLY}, such as a password, is one the mapper only reads, so it is in {@link
 * #forReading} alone.
 *
 * <p><b>Properties.</b> A property is {@code required} when the mapper refuses an object without
 * it, or when a registered {@link AnnotationLibrary} requires it. {@link
 * Builder#requireProperties()} requires the rest, unless they are optional or nullable.
 *
 * <p><b>Annotations.</b> Register an {@link AnnotationLibrary}, such as {@link
 * JakartaValidationAnnotations} or {@link OpenApiAnnotations}, with {@link Builder#annotations},
 * and its annotations add keywords on the fields of the types described and inside their types (as
 * in {@code List<@Size(max = 4) String>}). None is registered by default. Jackson's
 * {@code @JsonProperty}, {@code @JsonIgnore}, {@code @JsonValue} and the mapper's naming strategy
 * decide the members of the types described. Anything else is victools' to configure: see {@link
 * Builder#configure}.
 *
 * <p>Instances are immutable and safe to share.
 */
public final class JsonSchemas {

  static final String DEFS = "$defs";

  private static final String TYPE = "type";

  private final ObjectMapper mapper;

  /** Describes what the mapper reads. */
  private final SchemaGenerator reading;

  /** Describes what the mapper writes. */
  private final SchemaGenerator writing;

  private final AnnotationLibraries annotations;
  private final UndescribedAnnotations undescribed;
  private final PropertyNames read;
  private final PropertyNames written;

  /** Whether an object the mapper reads may have only the properties its schema lists. */
  private final boolean closed;

  private JsonSchemas(Builder builder) {
    this.mapper = builder.mapper;
    this.annotations = AnnotationLibraries.of(builder.annotations);
    this.undescribed = new UndescribedAnnotations(annotations, mapper);
    this.read = PropertyNames.read(mapper);
    this.written = PropertyNames.written(mapper);
    SchemaGeneratorConfigBuilder readingConfig = config(builder, read);
    this.closed =
        Boolean.TRUE.equals(
            readingConfig.getSetting(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT));
    this.reading = new SchemaGenerator(readingConfig.build());
    this.writing = new SchemaGenerator(config(builder, written).build());
  }

  /**
   * Creates schemas with the defaults.
   *
   * @param mapper the mapper that reads and writes the JSON
   * @return the schemas
   */
  public static JsonSchemas create(ObjectMapper mapper) {
    return builder(mapper).build();
  }

  /**
   * Starts building {@code JsonSchemas}.
   *
   * @param mapper the mapper that reads and writes the JSON
   * @return a builder
   */
  public static Builder builder(ObjectMapper mapper) {
    return new Builder(mapper);
  }

  /**
   * The mapper these schemas were built with.
   *
   * @return the mapper
   */
  public ObjectMapper mapper() {
    return mapper;
  }

  /**
   * The schema of the JSON the mapper accepts for {@code type}, as a standalone document.
   *
   * @param type the type to describe
   * @return the schema
   * @throws IllegalArgumentException if an annotation says something a schema cannot, or {@code
   *     type} is {@code void}
   */
  public ObjectNode forReading(Class<?> type) {
    return forReading(TypeRef.of(Objects.requireNonNull(type, TYPE)));
  }

  /**
   * The schema of the JSON the mapper accepts for {@code type}, as a standalone document.
   *
   * @param type the type to describe, such as {@code new TypeRef<List<Order>>() {}}. Annotations
   *     inside a type written out like that are read; a {@code TypeRef} made in another way has
   *     none
   * @return the schema
   * @throws IllegalArgumentException if an annotation says something a schema cannot, or {@code
   *     type} is {@code void}
   */
  public ObjectNode forReading(TypeRef<?> type) {
    return describe(Objects.requireNonNull(type, TYPE), reading, read, (_, _) -> {});
  }

  /**
   * The schema of the JSON the mapper produces for {@code type}, as a standalone document.
   *
   * @param type the type to describe
   * @return the schema
   * @throws IllegalArgumentException if an annotation says something a schema cannot, or {@code
   *     type} is {@code void}
   */
  public ObjectNode forWriting(Class<?> type) {
    return forWriting(TypeRef.of(Objects.requireNonNull(type, TYPE)));
  }

  /**
   * The schema of the JSON the mapper produces for {@code type}, as a standalone document. For what
   * a method returns, use {@link MethodSchemas#returns}: annotations on the method and inside its
   * return type are the method's, and a type alone doesn't have them.
   *
   * @param type the type to describe, such as {@code new TypeRef<List<Order>>() {}}. Annotations
   *     inside a type written out like that are read; a {@code TypeRef} made in another way has
   *     none
   * @return the schema
   * @throws IllegalArgumentException if an annotation says something a schema cannot, or {@code
   *     type} is {@code void}
   */
  public ObjectNode forWriting(TypeRef<?> type) {
    return forWriting(Objects.requireNonNull(type, TYPE), (_, _) -> {});
  }

  /** As {@link #forWriting(TypeRef)}, with {@code annotations} adding keywords to the schema. */
  ObjectNode forWriting(TypeRef<?> type, BiConsumer<TypeArguments, ObjectNode> annotations) {
    return describe(type, writing, written, annotations);
  }

  /** A builder of several schemas of what the mapper reads that share their definitions. */
  SchemaBuilder readingBuilder() {
    return reading.buildMultipleSchemaDefinitions();
  }

  /** To write keywords of the annotations of what the mapper reads into {@code defs}. */
  TypeArguments readingArguments(ObjectNode defs) {
    return new TypeArguments(defs, annotations, undescribed, read);
  }

  /** Whether an object the mapper reads may have only the properties its schema lists. */
  boolean closed() {
    return closed;
  }

  AnnotationLibraries annotations() {
    return annotations;
  }

  UndescribedAnnotations undescribed() {
    return undescribed;
  }

  private ObjectNode describe(
      TypeRef<?> type,
      SchemaGenerator generator,
      PropertyNames names,
      BiConsumer<TypeArguments, ObjectNode> annotations) {
    if (type.wrap().erasure() == Void.class) {
      throw new IllegalArgumentException(
          "Cannot describe " + type.type().getTypeName() + ": it has no value");
    }
    SchemaBuilder builder = generator.buildMultipleSchemaDefinitions();
    ObjectNode schema = builder.createSchemaReference(type.type());
    ObjectNode defs = builder.collectDefinitions(DEFS);
    TypeArguments annotated = new TypeArguments(defs, this.annotations, undescribed, names);
    annotated.describeFields(defs);
    annotated.describeFields(schema);
    try {
      annotated.describe(type, schema);
    } catch (IllegalArgumentException e) {
      throw UndescribedAnnotations.cannotDescribe(type.type().getTypeName(), e);
    }
    annotations.accept(annotated, schema);
    return finish(schema, defs, annotated);
  }

  /** Completes {@code schema} with the definitions it uses. */
  static ObjectNode finish(ObjectNode schema, ObjectNode defs, TypeArguments annotated) {
    annotated.removeUnshared(schema);
    if (!defs.isEmpty()) {
      schema.set(DEFS, defs);
    }
    SchemaNodes.dropRedundantBounds(schema);
    return schema;
  }

  private SchemaGeneratorConfigBuilder config(Builder builder, PropertyNames names) {
    SchemaGeneratorConfigBuilder config =
        new SchemaGeneratorConfigBuilder(
            mapper, SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON);
    // It defines nothing. Registered first, so it is shown the types your definitions describe too.
    config
        .forTypesInGeneral()
        .withCustomDefinitionProvider((type, _) -> {
          Class<?> erased = type.getErasedType();
          Collection<Method> described = names.getters(erased);
          undescribed.on(erased, described);
          if (names.builder(erased) != null) {
            undescribed.on(names.builder(erased), described);
          }
          undescribed.ofNoProperty(names.unlinked(erased));
          if (names.onlyReadAsObject(erased)) {
            undescribed.onWriting(erased, described);
          }
          return null;
        });
    describeMembers(config.forFields(), builder, names);
    // Getters without a field. Every other method is ignored below.
    describeMembers(config.forMethods(), builder, names);
    config.with(
        Option.GETTER_METHODS,
        Option.NONSTATIC_NONVOID_NONGETTER_METHODS,
        Option.FIELDS_DERIVED_FROM_ARGUMENTFREE_METHODS);
    config
        .forFields()
        .withInstanceAttributeOverride((node, field, _) -> {
          dropMapValues(node, field, names);
          TypeArguments.mark(field, names.elements(field), names.reformatted(field), node);
        });
    config
        .forMethods()
        .withInstanceAttributeOverride((node, getter, _) ->
            TypeArguments.mark(getter, names.elements(getter), names.reformatted(getter), node));
    config.with(Option.FLATTENED_OPTIONALS);
    config.with(Option.MAP_VALUES_AS_ADDITIONAL_PROPERTIES);
    annotations.configure(config);
    // No enum options: BindingDefinitions asks the mapper for every enum's values, where the
    // module's own enum definitions always say "string", even for an int @JsonValue.
    config.with(
        new JacksonSchemaModule() {
          /** The module can't tell a field ignored in one direction from one ignored in both. */
          @Override
          protected boolean shouldIgnoreField(FieldScope field) {
            return !names.used(field);
          }

          /**
           * What is read is never read-only, though a builder may read what its type only writes.
           */
          @Override
          protected boolean getReadOnlyCheck(MemberScope<?, ?> member) {
            return names.areWritten() && super.getReadOnlyCheck(member);
          }

          @Override
          protected boolean shouldIgnoreMethod(MethodScope method) {
            return !names.used(method);
          }
        });
    AddedProperties added =
        new AddedProperties(names, annotations, undescribed, builder.requireProperties);
    config.forTypesInGeneral().withTypeAttributeOverride(added);
    builder.customizer.accept(config);
    // After your own definitions, so they win; still ahead of the generator's built-in ones.
    config
        .forFields()
        .withTargetTypeOverridesResolver(
            field -> field.isFakeContainerItemScope() ? null : List.of(names.mappedType(field)));
    config.forFields().withCustomDefinitionProvider((field, _) -> definition(field, names));
    config.forMethods().withCustomDefinitionProvider((getter, _) -> definition(getter, names));
    config
        .forTypesInGeneral()
        .withCustomDefinitionProvider(
            new BindingDefinitions(mapper, undescribed, names::onlyReadAsObject))
        .withCustomDefinitionProvider(added);
    // Hides it from the Jackson module, which would describe such a property in its own way.
    config.withAnnotationInclusionOverride(JsonUnwrapped.class, AnnotationInclusion.DONT_INCLUDE);
    return config;
  }

  /** The generator describes the values of any map, even one that isn't read as a map. */
  private static void dropMapValues(ObjectNode node, FieldScope field, PropertyNames names) {
    if (names.onlyReadAsObject(field.getType().getErasedType())) {
      AddedProperties.dropMapValues(node);
    }
  }

  private static CustomPropertyDefinition definition(
      MemberScope<?, ?> member, PropertyNames names) {
    if (member.isFakeContainerItemScope() || names.definition(member) == null) {
      return null;
    }
    return new CustomPropertyDefinition(names.definition(member).deepCopy());
  }

  private <M extends MemberScope<?, ?>> void describeMembers(
      SchemaGeneratorConfigPart<M> members, Builder builder, PropertyNames names) {
    members
        // Registered before the Jackson module so it wins: victools takes the first name given.
        .withPropertyNameOverrideResolver(names::nameOf)
        // One marked @Nullable admits null, as the mapper reads and writes it. Its items don't.
        .withNullableCheck(member ->
            !member.isFakeContainerItemScope() && names.nullable(member) ? Boolean.TRUE : null)
        .withRequiredCheck(names::enforced)
        .withRequiredCheck(
            member -> names.elements(member).stream().anyMatch(annotations::requires));
    if (builder.requireProperties) {
      members.withRequiredCheck(names::expected);
    }
  }

  /** Builds {@link JsonSchemas}. */
  public static final class Builder {

    private final ObjectMapper mapper;
    private Consumer<SchemaGeneratorConfigBuilder> customizer = config -> {};
    private final List<AnnotationLibrary> annotations = new ArrayList<>();
    private boolean requireProperties;

    private Builder(ObjectMapper mapper) {
      this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    /**
     * Registers an annotation library, whose annotations then add keywords on the fields of the
     * types described, and on the parameters and results of methods. Libraries run in registration
     * order. Limits all hold in any order, but where two write the same text, such as a
     * description, the one registered last wins: register one that changes what another writes
     * after it.
     *
     * <pre>{@code
     * JsonSchemas.builder(mapper)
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
     * the settings that describe what the mapper reads, and for those that describe what it writes.
     * Each call adds to the ones before, and is given the settings after them.
     *
     * @param customizer receives the settings
     * @return this builder
     */
    public Builder configure(Consumer<SchemaGeneratorConfigBuilder> customizer) {
      this.customizer = this.customizer.andThen(Objects.requireNonNull(customizer, "customizer"));
      return this;
    }

    /**
     * Builds the schemas.
     *
     * @return the schemas
     */
    public JsonSchemas build() {
      return new JsonSchemas(this);
    }
  }
}
