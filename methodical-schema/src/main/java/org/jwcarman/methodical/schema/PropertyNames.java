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

import com.fasterxml.classmate.ResolvedType;
import com.fasterxml.classmate.TypeBindings;
import com.fasterxml.classmate.TypeResolver;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.Nulls;
import com.github.victools.jsonschema.generator.FieldScope;
import com.github.victools.jsonschema.generator.MemberScope;
import com.github.victools.jsonschema.generator.MethodScope;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.jwcarman.methodical.Nullables;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.AnnotationIntrospector;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.AnnotatedField;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.AnnotatedMethod;
import tools.jackson.databind.introspect.AnnotatedParameter;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.introspect.ClassIntrospector;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.util.NameTransformer;

/**
 * How the mapper reads, or writes, each field of a described type, and each getter it writes a
 * property without a field by, as its own introspection gives it: the name it uses for the field,
 * so the mapper's naming strategy, {@code @JsonNaming}, {@code @JsonProperty} and mixins all agree
 * with it; and whether it uses the field at all, so one it drops ({@code @JsonIgnoreProperties},
 * {@code @JsonIncludeProperties}, a config override, read-only or write-only access, or an accessor
 * for the other direction alone) is left out; and whether an object can be without it. What the
 * mapper reads with a builder, it reads by the builder's properties. Adapted from clew.
 */
final class PropertyNames {

  private static final Set<Class<?>> OPTIONALS =
      Set.of(Optional.class, OptionalInt.class, OptionalLong.class, OptionalDouble.class);

  private static final TypeResolver TYPES = new TypeResolver();

  private final ObjectMapper mapper;
  private final boolean writing;
  private final boolean refusesMissingPrimitive;
  private final Function<Class<?>, Map<String, Property>> introspection;
  private final Map<Class<?>, Map<String, Property>> views = new ConcurrentHashMap<>();

  private PropertyNames(ObjectMapper mapper, boolean writing) {
    this.mapper = mapper;
    this.writing = writing;
    this.refusesMissingPrimitive = refusesMissingPrimitive(mapper);
    this.introspection = writing ? this::write : this::read;
  }

  /** The properties as {@code mapper} reads them. */
  static PropertyNames read(ObjectMapper mapper) {
    return new PropertyNames(mapper, false);
  }

  /** The properties as {@code mapper} writes them. */
  static PropertyNames written(ObjectMapper mapper) {
    return new PropertyNames(mapper, true);
  }

  /**
   * Whether {@code mapper} refuses an object without a value for a primitive creator property.
   * Asked by trying, since {@code FAIL_ON_NULL_FOR_PRIMITIVES} decides it before Jackson 3.2 but
   * not after.
   */
  private static boolean refusesMissingPrimitive(ObjectMapper mapper) {
    try {
      mapper.readValue("{}", Primitive.class);
      return false;
    } catch (JacksonException _) {
      return true;
    }
  }

  /**
   * The name the mapper uses for {@code member}, or {@code null} when it drops it, or describes it
   * by its field. For an inherited one the subclass is introspected, so the subclass's own naming
   * applies.
   */
  String nameOf(MemberScope<?, ?> member) {
    return find(member)
        .filter(property -> unwrapped(ownerOf(member), property).isEmpty())
        .map(Property::name)
        .orElse(null);
  }

  /** Whether {@code member} is one the mapper reads, or writes, a property by. */
  boolean used(MemberScope<?, ?> member) {
    return nameOf(member) != null;
  }

  /** Whether the mapper refuses an object without {@code member}. */
  boolean enforced(MemberScope<?, ?> member) {
    return propertyOf(member).enforced();
  }

  /**
   * Whether an object should have {@code member}: the mapper reads it from the object, or always
   * writes it, and it is neither an {@code Optional} of any kind nor {@link #nullable}.
   */
  boolean expected(MemberScope<?, ?> member) {
    return propertyOf(member).supplied()
        && !OPTIONALS.contains(member.getDeclaredType().getErasedType())
        && !OPTIONALS.contains(typeOf(member).getErasedType())
        && !nullable(member);
  }

  /**
   * Whether the member, or anything the mapper reads or writes it by (a getter, a setter or a
   * creator parameter, mixins included), is marked {@code @Nullable}. A primitive is never null.
   */
  boolean nullable(MemberScope<?, ?> member) {
    return !typeOf(member).isPrimitive()
        && (member instanceof FieldScope field && Nullables.isMarkedNullable(field.getRawMember())
            || propertyOf(member).nullable());
  }

  /**
   * What declares the property of {@code field} besides the field and its getter: the parameter of
   * a creator, or else of a setter, that the mapper gives the value to, and the field and getter of
   * a builder. Nothing when these are the properties it writes.
   */
  List<AnnotatedElement> inputs(FieldScope field) {
    return propertyOf(field).inputs().stream()
        .filter(input -> !input.equals(field.getRawMember()))
        .toList();
  }

  /**
   * The type to describe {@code field} by: that of the getter the mapper writes it by, or of the
   * parameter it reads it to. A field that has a subtype of that one says more, so it keeps its
   * own.
   */
  ResolvedType mappedType(FieldScope field) {
    ResolvedType type = typeOf(field);
    Class<?> declared = field.getDeclaredType().getErasedType();
    boolean wider =
        type.getErasedType() != declared && type.getErasedType().isAssignableFrom(declared);
    return wider ? field.getDeclaredType() : type;
  }

  /**
   * The properties of {@code type} in whose place the mapper reads, or writes, the properties of
   * their own types ({@code @JsonUnwrapped}).
   */
  List<Unwrapped> unwrapped(ResolvedType type) {
    return annotated(type.getErasedType()).values().stream()
        .flatMap(property -> unwrapped(type, property).stream())
        .toList();
  }

  private Optional<Unwrapped> unwrapped(ResolvedType owner, Property property) {
    return Optional.ofNullable(property.unwrapping())
        .map(unwrapping -> {
          ResolvedType type = resolve(owner, unwrapping.accessor(), unwrapping.type());
          boolean orNone = type.getErasedType() == Optional.class;
          return new Unwrapped(
              orNone ? type.getTypeParameters().getFirst() : type,
              unwrapping.names(),
              orNone || property.nullable() || !property.supplied(),
              unwrapping.elements());
        })
        .filter(unwrapped -> !writing || writtenAsObject(unwrapped.type().getErasedType()));
  }

  /** The mapper ignores {@code @JsonUnwrapped} on a value it doesn't write as an object. */
  private boolean writtenAsObject(Class<?> type) {
    return WrittenShapes.of(type, mapper).isObject();
  }

  /** The type of the value the mapper writes, or reads. */
  private ResolvedType typeOf(MemberScope<?, ?> member) {
    Property property = propertyOf(member);
    if (property.getter() != null) {
      return resolve(ownerOf(member), property.getter());
    }
    return property.inputs().isEmpty()
        ? member.getDeclaredType()
        : resolve(ownerOf(member), property.inputs().getFirst());
  }

  private ResolvedType resolve(ResolvedType owner, AnnotatedElement element) {
    return resolve(owner, memberOf(element), genericType(element));
  }

  private ResolvedType resolve(ResolvedType owner, Member accessor, Type type) {
    Class<?> builder = builder(owner.getErasedType());
    ResolvedType declaring =
        (builder == null ? owner : bound(builder, owner.getTypeBindings()))
            .findSupertype(accessor.getDeclaringClass());
    return TYPES.resolve(declaring.getTypeBindings(), type);
  }

  /**
   * {@code builder} as the mapper has it: each of its type parameters is what the one of the same
   * name is in {@code bindings}, those of the type it builds, or else any its bound allows.
   */
  private ResolvedType bound(Class<?> builder, TypeBindings bindings) {
    if (!mapper.deserializationConfig().isEnabled(MapperFeature.INFER_BUILDER_TYPE_BINDINGS)) {
      return TYPES.resolve(builder);
    }
    Type[] arguments =
        Arrays.stream(builder.getTypeParameters())
            .map(parameter ->
                Optional.ofNullable(bindings.findBoundType(parameter.getName()))
                    .orElseGet(() -> TYPES.resolve(bindings, parameter.getBounds()[0])))
            .toArray(Type[]::new);
    return TYPES.resolve(builder, arguments);
  }

  /** What the mapper builds {@code type} with, or null, as when these are what it writes. */
  Class<?> builder(Class<?> type) {
    return writing ? null : builderOf(type);
  }

  /** Whether these are the properties the mapper writes, and not those it reads. */
  boolean areWritten() {
    return writing;
  }

  /**
   * Whether the mapper reads {@code type} from an object, with a builder, and writes something
   * else: one value, a list or a map. Its fields say nothing about that object.
   */
  boolean onlyReadAsObject(Class<?> type) {
    return builder(type) != null
        && (mapper.getTypeFactory().constructType(type).isContainerType()
            || ScalarShape.of(type, mapper) != null);
  }

  /** What the mapper writes for {@code member} when its type doesn't say, or null. */
  ObjectNode definition(MemberScope<?, ?> member) {
    return propertyOf(member).definition();
  }

  /** Whether the mapper reads and writes {@code member} in a format other than its type's own. */
  boolean reformatted(MemberScope<?, ?> member) {
    return propertyOf(member).reformatted();
  }

  /** The properties the mapper gives to a parameter or a builder, and no field of {@code type}. */
  List<Input> inputs(ResolvedType type) {
    return annotated(type.getErasedType()).values().stream()
        .filter(property -> property.fieldless() && !property.inputs().isEmpty())
        .map(property -> input(type, property))
        .toList();
  }

  private Input input(ResolvedType owner, Property property) {
    ResolvedType type = resolve(owner, property.inputs().getFirst());
    boolean nullable = property.nullable() && !type.isPrimitive();
    boolean optional = nullable || OPTIONALS.contains(type.getErasedType());
    return new Input(
        property.name(),
        type,
        property.inputs(),
        property.enforced(),
        property.supplied() && !optional,
        nullable,
        property.reformatted());
  }

  /**
   * The getters that declare the properties of {@code type}, besides those of its fields: of a
   * property without one or an {@linkplain #unwrapped unwrapped} one, and of a builder.
   */
  Collection<Method> getters(Class<?> type) {
    return annotated(type).values().stream()
        .flatMap(property ->
            property.unwrapping() == null
                ? Stream.concat(
                    property.inputs().stream(),
                    Stream.of(property).filter(Property::fieldless).map(Property::getter))
                : property.unwrapping().elements().stream())
        .filter(Method.class::isInstance)
        .map(Method.class::cast)
        .toList();
  }

  /**
   * What declares something of {@code type}, or of the builder it is read with, that the mapper has
   * no property for: a field it can't tell the property of, such as {@code n} that {@code setName}
   * sets, one that another of its name hides, and what holds the properties it has no name for
   * ({@code @JsonAnySetter}). Not what is left out on purpose, or is only read, or only written.
   */
  List<AnnotatedElement> unlinked(Class<?> type) {
    if (ScalarShape.of(type, mapper) != null && !onlyReadAsObject(type)) {
      return List.of();
    }
    List<BeanDescription> itself = List.of(readingItself(type), writing(type));
    return Stream.concat(
            unlinked(type, itself, annotated(type).keySet()),
            Stream.ofNullable(builder(type))
                .flatMap(builder -> unlinked(builder, List.of(reading(type)), Set.of())))
        .toList();
  }

  private Stream<AnnotatedElement> unlinked(
      Class<?> type, List<BeanDescription> descriptions, Set<String> described) {
    List<AnnotatedElement> unnamed = descriptions.stream().flatMap(this::ofUnnamed).toList();
    Set<String> linked =
        descriptions.stream()
            .flatMap(description -> known(type, description))
            .filter(name -> unnamed.stream().noneMatch(element -> isNamed(element, name)))
            .collect(Collectors.toCollection(HashSet::new));
    linked.addAll(described);
    Stream<Field> fields =
        fields(type)
            .filter(field -> (field.getModifiers() & (Modifier.STATIC | Modifier.TRANSIENT)) == 0)
            // Once only: a field of a supertype by the same name is hidden.
            .filter(field -> !linked.remove(field.getName()));
    return Stream.concat(unnamed.stream(), fields).distinct();
  }

  /**
   * What declares the values without a property: a field, a getter, or, when they are read, the
   * parameters of a setter or that of a creator.
   */
  private Stream<AnnotatedElement> ofUnnamed(BeanDescription description) {
    Stream<AnnotatedElement> creators =
        description.findProperties().stream()
            .filter(this::holdsUnnamed)
            .map(property -> declared(property.getConstructorParameter()));
    Stream<AnnotatedElement> members =
        Stream.of(description.findAnySetterAccessor(), description.findAnyGetter())
            .filter(Objects::nonNull)
            .map(AnnotatedMember::getMember)
            .flatMap(member ->
                member instanceof Method method && method.getParameterCount() > 0
                    ? Stream.of(method.getParameters())
                    : Stream.of((AnnotatedElement) member));
    return Stream.concat(creators, members)
        .filter(element -> !writing || !(element instanceof Parameter));
  }

  private static boolean isNamed(AnnotatedElement unnamed, String property) {
    return switch (unnamed) {
      case Field field -> field.getName().equals(property);
      case Method getter -> UndescribedAnnotations.propertyOf(getter).equalsIgnoreCase(property);
      default -> false;
    };
  }

  /** The names of the properties the mapper has, and of the fields it leaves out on purpose. */
  private Stream<String> known(Class<?> type, BeanDescription description) {
    MapperConfig<?> config = mapper.deserializationConfig();
    AnnotationIntrospector annotations = config.getAnnotationIntrospector();
    Stream<String> left =
        StreamSupport.stream(description.getClassInfo().fields().spliterator(), false)
            .filter(field ->
                annotations.hasIgnoreMarker(config, field)
                    || annotations.findInjectableValue(config, field) != null)
            .map(AnnotatedField::getName);
    return Stream.of(
            description.findProperties().stream().map(BeanPropertyDefinition::getInternalName),
            renamed(type, description).values().stream(),
            description.getIgnoredPropertyNames().stream(),
            config
                .getDefaultPropertyIgnorals(description.getBeanClass(), description.getClassInfo())
                .getIgnored()
                .stream(),
            left)
        .flatMap(Function.identity());
  }

  /** Whether {@code property} is a creator's parameter for what the mapper has no property for. */
  private boolean holdsUnnamed(BeanPropertyDefinition property) {
    DeserializationConfig config = mapper.deserializationConfig();
    AnnotatedParameter creator = property.getConstructorParameter();
    return creator != null
        && Boolean.TRUE.equals(config.getAnnotationIntrospector().hasAnySetter(config, creator));
  }

  /** The JDK's own types annotate nothing, and Jackson can't introspect them all. */
  private Map<String, Property> annotated(Class<?> type) {
    return type.getClassLoader() == null ? Map.of() : views.computeIfAbsent(type, introspection);
  }

  private static Stream<Field> fields(Class<?> type) {
    return Stream.<Class<?>>iterate(type, Objects::nonNull, Class::getSuperclass)
        .flatMap(each -> Stream.of(each.getDeclaredFields()));
  }

  /** The property the mapper reads, or writes, by {@code member}, which it does use. */
  private Property propertyOf(MemberScope<?, ?> member) {
    return find(member).orElseThrow();
  }

  private static ResolvedType ownerOf(MemberScope<?, ?> member) {
    return member.getDeclaringTypeMembers().mainTypeAndOverrides().get(0).getType();
  }

  private Optional<Property> find(MemberScope<?, ?> member) {
    Class<?> owner = ownerOf(member).getErasedType();
    Map<String, Property> properties = views.computeIfAbsent(owner, introspection);
    if (member instanceof MethodScope method) {
      return properties.values().stream()
          .filter(property -> property.fieldless() && property.inputs().isEmpty())
          .filter(property -> property.getter().getName().equals(method.getDeclaredName()))
          .filter(_ -> method.getArgumentCount() == 0)
          .findFirst();
    }
    return Optional.ofNullable(properties.get(member.getDeclaredName()));
  }

  private Map<String, Property> read(Class<?> type) {
    DeserializationConfig config = mapper.deserializationConfig();
    BeanDescription description = reading(type);
    Set<String> ignored =
        config
            .getDefaultPropertyIgnorals(description.getBeanClass(), description.getClassInfo())
            .findIgnoredForDeserialization();
    Predicate<String> included = included(config, description);
    Class<?> builder = builder(type);
    Set<String> nullable = nullable(type);
    Set<String> fields = onlyReadAsObject(type) ? Set.of() : describedFields(type);
    Map<String, String> renamed = renamed(type, description);
    Map<String, String> ofBuilders = builder == null ? Map.of() : renamed(builder, description);
    Map<String, Property> read = new LinkedHashMap<>();
    List<BeanPropertyDefinition> properties = description.findProperties();
    // Among the properties too when it is a record's component. Known once they are collected.
    Set<String> unread = description.getIgnoredPropertyNames();
    for (BeanPropertyDefinition property : properties) {
      String name = property.getName();
      if (property.couldDeserialize()
          && !unread.contains(property.getInternalName())
          && !ignored.contains(name)
          && included.test(name)
          && !isBackReference(property)
          && !holdsUnnamed(property)) {
        String field = fieldOf(property, renamed);
        List<AnnotatedElement> own = declaring(type, field, property);
        List<AnnotatedElement> ofBuilder =
            builder == null
                ? List.of()
                : declaring(builder, fieldOf(property, ofBuilders), property);
        Unwrapping unwrapping =
            unwrapping(
                property,
                property.getPrimaryMember(),
                Stream.concat(own.stream(), ofBuilder.stream()),
                config);
        boolean fieldless = !fields.contains(field) && unwrapping == null;
        List<AnnotatedElement> inputs =
            Stream.of(
                    List.of(declared(property.getPrimaryMember())),
                    fieldless ? own : otherGetters(type, field, property),
                    ofBuilder)
                .flatMap(List::stream)
                .distinct()
                .toList();
        read.put(
            field,
            new Property(
                name,
                !injected(property.getConstructorParameter(), config),
                enforced(property, config),
                nullable.contains(field)
                    || nullable.contains(property.getInternalName())
                    || ofBuilder.stream().anyMatch(PropertyNames::markedNullable),
                inputs,
                null,
                fieldless,
                null,
                hasPattern(property.getPrimaryMember()),
                unwrapping));
      }
    }
    return read;
  }

  private Map<String, Property> write(Class<?> type) {
    SerializationConfig config = mapper.serializationConfig();
    BeanDescription description = writing(type);
    Set<String> ignored =
        config
            .getDefaultPropertyIgnorals(type, description.getClassInfo())
            .findIgnoredForSerialization();
    Predicate<String> included = included(config, description);
    Set<String> nullable = nullable(type);
    Set<String> fields = describedFields(type);
    Map<String, String> renamed = renamed(type, description);
    WrittenShapes shapes = WrittenShapes.of(type, mapper);
    Map<String, Property> written = new LinkedHashMap<>();
    for (BeanPropertyDefinition property : description.findProperties()) {
      String name = property.getName();
      if (property.couldSerialize()
          && !property.getAccessor().equals(description.findAnyGetter())
          && !ignored.contains(name)
          && included.test(name)
          && !isBackReference(property)) {
        String field = fieldOf(property, renamed);
        boolean fieldless = !fields.contains(field) && shapes.isObject();
        written.put(
            field,
            new Property(
                name,
                alwaysWritten(property, description, config),
                false,
                nullable.contains(property.getInternalName()),
                fieldless ? List.of() : otherGetters(type, field, property),
                getter(property),
                fieldless,
                shapes.definition(property),
                hasPattern(property.getAccessor())
                    || WrittenShapes.shapeOf(property) == JsonFormat.Shape.BINARY,
                unwrapping(property, property.getAccessor(), Stream.empty(), config)));
      }
    }
    return written;
  }

  private static Unwrapping unwrapping(
      BeanPropertyDefinition property,
      AnnotatedMember accessor,
      Stream<AnnotatedElement> others,
      MapperConfig<?> config) {
    NameTransformer names =
        config.getAnnotationIntrospector().findUnwrappingNameTransformer(config, accessor);
    if (names == null) {
      return null;
    }
    Stream<AnnotatedElement> used =
        Stream.of(
                property.getField(),
                property.getGetter(),
                property.getSetter(),
                property.getConstructorParameter())
            .filter(Objects::nonNull)
            .map(PropertyNames::declared);
    return new Unwrapping(
        names,
        accessor.getMember(),
        genericType(declared(accessor)),
        Stream.concat(used, others).distinct().toList());
  }

  /** The field, the getter, or the parameter of a setter or creator that {@code member} is. */
  private static AnnotatedElement declared(AnnotatedMember member) {
    return switch (member) {
      case AnnotatedParameter creator -> declared(creator);
      case AnnotatedMethod setter when setter.getParameterCount() == 1 ->
          setter.getAnnotated().getParameters()[0];
      default -> (AnnotatedElement) member.getMember();
    };
  }

  private static Type genericType(AnnotatedElement element) {
    return switch (element) {
      case Parameter parameter -> parameter.getParameterizedType();
      case Method getter -> getter.getGenericReturnType();
      default -> ((Field) element).getGenericType();
    };
  }

  /** What declares {@code element}, a parameter, a field or a method. */
  static Member memberOf(AnnotatedElement element) {
    return element instanceof Parameter parameter
        ? parameter.getDeclaringExecutable()
        : (Member) element;
  }

  /** The field of {@code type} that has a property's name, and the getter that writes it. */
  private List<AnnotatedElement> declaring(Class<?> type, String internalName) {
    return Stream.concat(
            fields(type)
                .filter(field -> !Modifier.isStatic(field.getModifiers()))
                .filter(field -> field.getName().equals(internalName))
                .limit(1)
                .map(AnnotatedElement.class::cast),
            Stream.ofNullable(getter(type, internalName)))
        .toList();
  }

  /**
   * As {@link #declaring}, with every getter that is named after the property. The mapper needn't
   * use them, and nothing else describes them when no field does.
   */
  private List<AnnotatedElement> withGetters(Class<?> type, String internalName) {
    Stream<Method> named =
        Stream.concat(UndescribedAnnotations.allGetters(type), valueMethod(type))
            .filter(
                getter -> UndescribedAnnotations.propertyOf(getter).equalsIgnoreCase(internalName));
    return Stream.concat(declaring(type, internalName).stream(), named).distinct().toList();
  }

  /** The method whose value the mapper writes {@code type} as, such as a record's accessor. */
  private Stream<Method> valueMethod(Class<?> type) {
    return Stream.ofNullable(writing(type).findJsonValueAccessor())
        .map(AnnotatedMember::getMember)
        .filter(Method.class::isInstance)
        .map(Method.class::cast);
  }

  /** What declares {@code property} in {@code type}, which may call it as its field, or not. */
  private List<AnnotatedElement> declaring(
      Class<?> type, String field, BeanPropertyDefinition property) {
    return Stream.of(field, property.getInternalName())
        .flatMap(name -> withGetters(type, name).stream())
        .distinct()
        .toList();
  }

  /** The getters named after the property, when {@code field}, whose own are found, is not. */
  private List<AnnotatedElement> otherGetters(
      Class<?> type, String field, BeanPropertyDefinition property) {
    String internal = property.getInternalName();
    return field.equals(internal) ? List.of() : withGetters(type, internal);
  }

  private static String fieldOf(BeanPropertyDefinition property, Map<String, String> renamed) {
    return renamed.getOrDefault(property.getInternalName(), property.getInternalName());
  }

  /**
   * The properties of {@code description} that {@code type} has by another name of its own: those
   * whose field the mapper knows, by {@code @JsonProperty}, those it calls the same in both, and
   * those whose field has the mapper's name. By the name in {@code description}, that of the type.
   *
   * @param description how the mapper reads or writes {@code type}, or reads its builder
   */
  private Map<String, String> renamed(Class<?> type, BeanDescription description) {
    Set<String> fields = fields(type).map(Field::getName).collect(Collectors.toSet());
    Set<String> taken =
        description.findProperties().stream()
            .map(BeanPropertyDefinition::getInternalName)
            .collect(Collectors.toSet());
    Map<String, String> renamed = new HashMap<>();
    for (BeanPropertyDefinition property : description.findProperties()) {
      String internal = property.getInternalName();
      if (!fields.contains(internal)) {
        List<BeanPropertyDefinition> same =
            Stream.concat(Stream.of(property), properties(type))
                .filter(each ->
                    each.getInternalName().equals(internal)
                        || each.getName().equals(property.getName()))
                .toList();
        Stream<String> linked =
            same.stream()
                .map(BeanPropertyDefinition::getField)
                .filter(Objects::nonNull)
                .map(AnnotatedField::getName);
        // The mapper has no property for a private field that nothing reads or sets.
        Stream<String> named = Stream.concat(linked, Stream.of(property.getName()));
        Stream.concat(
                named.filter(fields::contains),
                same.stream().map(BeanPropertyDefinition::getInternalName))
            .filter(name -> !taken.contains(name))
            .findFirst()
            .ifPresent(name -> renamed.put(internal, name));
      }
    }
    return renamed;
  }

  /** The properties {@code type} has by itself, whatever builds it. */
  private Stream<BeanPropertyDefinition> properties(Class<?> type) {
    return Stream.of(writing(type), readingItself(type))
        .flatMap(description -> description.findProperties().stream());
  }

  /** The getter {@code type} has for a property, which a builder it is read with may not. */
  private Method getter(Class<?> type, String internalName) {
    return writing(type).findProperties().stream()
        .filter(property -> property.getInternalName().equals(internalName))
        .map(PropertyNames::getter)
        .filter(Objects::nonNull)
        .findFirst()
        .orElse(null);
  }

  private static Method getter(BeanPropertyDefinition property) {
    return property.hasGetter() ? property.getGetter().getAnnotated() : null;
  }

  private static boolean hasPattern(AnnotatedMember member) {
    JsonFormat format = member.getAnnotation(JsonFormat.class);
    return format != null && !format.pattern().isEmpty();
  }

  /** The names of the fields the generator describes, unless your own settings leave one out. */
  private static Set<String> describedFields(Class<?> type) {
    return fields(type)
        .filter(field -> (field.getModifiers() & (Modifier.STATIC | Modifier.TRANSIENT)) == 0)
        .map(Field::getName)
        .collect(Collectors.toSet());
  }

  /** How the mapper reads {@code type}: that of the builder, when it uses one. */
  private BeanDescription reading(Class<?> type) {
    Class<?> builder = builderOf(type);
    return builder == null
        ? readingItself(type)
        : mapper
            .deserializationConfig()
            .classIntrospectorInstance()
            .introspectForDeserializationWithBuilder(
                mapper.getTypeFactory().constructType(builder), readingItself(type));
  }

  private BeanDescription readingItself(Class<?> type) {
    ClassIntrospector introspector = mapper.deserializationConfig().classIntrospectorInstance();
    JavaType javaType = mapper.getTypeFactory().constructType(type);
    return introspector.introspectForDeserialization(
        javaType, introspector.introspectClassAnnotations(javaType));
  }

  /** The class the mapper builds {@code type} with ({@code @JsonDeserialize(builder)}), or null. */
  private Class<?> builderOf(Class<?> type) {
    DeserializationConfig config = mapper.deserializationConfig();
    JavaType javaType = mapper.getTypeFactory().constructType(type);
    return config
        .getAnnotationIntrospector()
        .findPOJOBuilder(
            config, config.classIntrospectorInstance().introspectClassAnnotations(javaType));
  }

  private BeanDescription writing(Class<?> type) {
    ClassIntrospector introspector = mapper.serializationConfig().classIntrospectorInstance();
    JavaType javaType = mapper.getTypeFactory().constructType(type);
    return introspector.introspectForSerialization(
        javaType, introspector.introspectClassAnnotations(javaType));
  }

  /** The fields marked {@code @Nullable} on a member of either direction. */
  private Set<String> nullable(Class<?> type) {
    return Stream.of(reading(type), writing(type))
        .flatMap(description -> description.findProperties().stream())
        .filter(PropertyNames::markedNullable)
        .map(BeanPropertyDefinition::getInternalName)
        .collect(Collectors.toSet());
  }

  private static boolean markedNullable(BeanPropertyDefinition property) {
    return Stream.of(
            property.getField(),
            property.getGetter(),
            property.getSetter(),
            property.getConstructorParameter())
        .filter(Objects::nonNull)
        .anyMatch(PropertyNames::markedNullable);
  }

  /** Its annotations as the mapper has them, mixins included, and those on its type. */
  private static boolean markedNullable(AnnotatedMember member) {
    return member.annotations().anyMatch(Nullables::isNullable)
        || switch (member) {
          case AnnotatedField field -> Nullables.isMarkedNullable(field.getAnnotated());
          case AnnotatedParameter creator -> Nullables.isMarkedNullable(declared(creator));
          default -> markedNullable(((AnnotatedMethod) member).getAnnotated());
        };
  }

  private static boolean markedNullable(AnnotatedElement ofBuilder) {
    return ofBuilder instanceof Field field
        ? Nullables.isMarkedNullable(field)
        : markedNullable((Method) ofBuilder);
  }

  private static boolean markedNullable(Method accessor) {
    return Nullables.isMarkedNullable(accessor)
        || Arrays.stream(accessor.getParameters()).anyMatch(Nullables::isMarkedNullable);
  }

  private static Parameter declared(AnnotatedParameter creator) {
    return ((Executable) creator.getOwner().getMember()).getParameters()[creator.getIndex()];
  }

  /** A {@code @JsonBackReference}, which the mapper sets itself and doesn't write. */
  private static boolean isBackReference(BeanPropertyDefinition property) {
    AnnotationIntrospector.ReferenceProperty reference = property.findReferenceType();
    return reference != null && reference.isBackReference();
  }

  /** Whether an inclusion list, when the type has one, has a property's name. */
  private static Predicate<String> included(MapperConfig<?> config, BeanDescription description) {
    Set<String> included =
        config
            .getDefaultPropertyInclusions(description.getBeanClass(), description.getClassInfo())
            .getIncluded();
    return name -> included == null || included.contains(name);
  }

  /**
   * Whether the mapper writes the property whatever its value is. {@code @JsonInclude} is looked
   * for where Jackson does, a later one winning: the mapper, the class, the class's config
   * override, the config override of the property's type, and the property.
   */
  private static boolean alwaysWritten(
      BeanPropertyDefinition property, BeanDescription description, SerializationConfig config) {
    Class<?> type = property.getRawPrimaryType();
    JsonInclude.Value ofClass =
        config
            .getDefaultPropertyInclusion()
            .withOverrides(description.findPropertyInclusion(JsonInclude.Value.empty()))
            .withOverrides(
                config.getDefaultPropertyInclusion(
                    description.getBeanClass(), JsonInclude.Value.empty()));
    JsonInclude.Value inclusion =
        config.getDefaultInclusion(type, type, ofClass).withOverrides(property.findInclusion());
    return switch (inclusion.getValueInclusion()) {
      case ALWAYS, USE_DEFAULTS -> true;
      case NON_NULL, NON_ABSENT, NON_EMPTY -> type.isPrimitive();
      default -> false;
    };
  }

  /** Whether the application supplies the value ({@code @JacksonInject}) and not the caller. */
  private static boolean injected(AnnotatedParameter creator, DeserializationConfig config) {
    return creator != null
        && config.getAnnotationIntrospector().findInjectableValue(config, creator) != null;
  }

  /** Whether the mapper refuses an object without this property: only ever a creator's. */
  private boolean enforced(BeanPropertyDefinition property, DeserializationConfig config) {
    AnnotatedParameter creator = property.getConstructorParameter();
    if (creator == null || injected(creator, config)) {
      return false;
    }
    if (property.isRequired()
        || config.isEnabled(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
        || property.getMetadata().getValueNulls() == Nulls.FAIL) {
      return true;
    }
    Class<?> type = property.getRawPrimaryType();
    if (type.isPrimitive()) {
      return refusesMissingPrimitive;
    }
    return config.isEnabled(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
        && !OPTIONALS.contains(type);
  }

  /**
   * How a property is read, or written. Each is kept by its field's name, or what Jackson makes of
   * its getter's.
   *
   * @param name the name the mapper uses for it
   * @param supplied whether it is read from the object, and not injected; or is always written
   * @param enforced whether the mapper refuses an object without it
   * @param nullable whether an accessor or creator parameter is marked {@code @Nullable}
   * @param inputs what declares it, if read, besides a field of the type and its getter: first what
   *     it is read to, a creator's or setter's parameter or else the field
   * @param getter the getter it is written by, or null
   * @param fieldless whether no field describes it
   * @param definition what is written for it when its type doesn't say, or null
   * @param reformatted whether it has a format other than its type's own
   * @param unwrapping how its type's properties take its place, or null
   */
  private record Property(
      String name,
      boolean supplied,
      boolean enforced,
      boolean nullable,
      List<AnnotatedElement> inputs,
      Method getter,
      boolean fieldless,
      ObjectNode definition,
      boolean reformatted,
      Unwrapping unwrapping) {}

  /**
   * A property that is read to a parameter or a builder, and that no field describes.
   *
   * @param name the mapper's name for it
   * @param type the type of its value
   * @param elements what declares it: first what it is read to, a creator's or setter's parameter
   *     or the field of a builder; then its field and getter, and those of a builder
   * @param enforced whether the mapper refuses an object without it
   * @param expected whether an object should have it, being neither optional nor injected
   * @param nullable whether it is marked {@code @Nullable}
   * @param reformatted whether it has a format other than its type's own
   */
  record Input(
      String name,
      ResolvedType type,
      List<AnnotatedElement> elements,
      boolean enforced,
      boolean expected,
      boolean nullable,
      boolean reformatted) {}

  /**
   * How a property marked {@code @JsonUnwrapped} is.
   *
   * @param names adds the prefix and suffix
   * @param accessor what the mapper reads or writes the property by
   * @param type the declared type of its value
   * @param elements what else it is declared by: its field, getter, setter and creator parameter
   */
  private record Unwrapping(
      NameTransformer names, Member accessor, Type type, List<AnnotatedElement> elements) {}

  /**
   * A property with those of {@code type} in its place.
   *
   * @param type the type whose properties they are
   * @param names adds the prefix and suffix
   * @param optional whether there can be no value, and so none of them
   * @param elements what declares the property
   */
  record Unwrapped(
      ResolvedType type, NameTransformer names, boolean optional, List<AnnotatedElement> elements) {

    /** The mapper's name for the property that {@code type} calls {@code name}. */
    String nameOf(String name) {
      return names.transform(name);
    }
  }

  /** What {@link #refusesMissingPrimitive} tries to read. */
  private record Primitive(int value) {

    /** Annotated so that a mapper that sees only annotated creators sees it. */
    @JsonCreator
    Primitive(@JsonProperty("value") int value) {
      this.value = value;
    }
  }
}
