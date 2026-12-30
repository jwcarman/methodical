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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.Nulls;
import com.github.victools.jsonschema.generator.FieldScope;
import com.github.victools.jsonschema.generator.MemberScope;
import com.github.victools.jsonschema.generator.MethodScope;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jwcarman.methodical.Nullables;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.AnnotationIntrospector;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.AnnotatedMethod;
import tools.jackson.databind.introspect.AnnotatedParameter;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.introspect.ClassIntrospector;
import tools.jackson.databind.jsonFormatVisitors.JsonFormatVisitorWrapper;
import tools.jackson.databind.jsonFormatVisitors.JsonObjectFormatVisitor;

/**
 * How the mapper reads, or writes, each field of a described type, and each getter it writes a
 * property without a field by, as its own introspection gives it: the name it uses for the field,
 * so the mapper's naming strategy, {@code @JsonNaming}, {@code @JsonProperty} and mixins all agree
 * with it; and whether it uses the field at all, so one it drops ({@code @JsonIgnoreProperties},
 * {@code @JsonIncludeProperties}, a config override, read-only or write-only access, or an accessor
 * for the other direction alone) is left out; and whether an object can be without it. Adapted from
 * clew.
 */
final class PropertyNames {

  private static final Set<Class<?>> OPTIONALS =
      Set.of(Optional.class, OptionalInt.class, OptionalLong.class, OptionalDouble.class);

  private final ObjectMapper mapper;
  private final boolean refusesMissingPrimitive;
  private final Function<Class<?>, View> introspection;
  private final Map<Class<?>, View> views = new ConcurrentHashMap<>();

  private PropertyNames(ObjectMapper mapper, boolean writing) {
    this.mapper = mapper;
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
    return viewOf(member).names().get(propertyOf(member));
  }

  /** Whether {@code member} is one the mapper reads, or writes, a property by. */
  boolean used(MemberScope<?, ?> member) {
    return nameOf(member) != null;
  }

  /** Whether the mapper refuses an object without {@code member}. */
  boolean enforced(MemberScope<?, ?> member) {
    return viewOf(member).enforced().contains(propertyOf(member));
  }

  /**
   * Whether an object should have {@code member}: the mapper reads it from the object, or always
   * writes it, and it is neither an {@code Optional} of any kind nor {@link #nullable}.
   */
  boolean expected(MemberScope<?, ?> member) {
    return viewOf(member).supplied().contains(propertyOf(member))
        && !OPTIONALS.contains(member.getDeclaredType().getErasedType())
        && !nullable(member);
  }

  /**
   * Whether the member, or anything the mapper reads or writes it by (a getter, a setter or a
   * creator parameter, mixins included), is marked {@code @Nullable}. A primitive is never null.
   */
  boolean nullable(MemberScope<?, ?> member) {
    return !member.getDeclaredType().isPrimitive()
        && (member instanceof FieldScope field && Nullables.isMarkedNullable(field.getRawMember())
            || viewOf(member).nullable().contains(propertyOf(member)));
  }

  /**
   * The parameter the mapper gives {@code field}'s value to, a creator's or else a setter's; null
   * when it sets the field itself, or when these are the properties it writes.
   */
  Parameter input(FieldScope field) {
    return viewOf(field).inputs().get(field.getDeclaredName());
  }

  /** The parameters the mapper gives a property of {@code type} to that no field is named after. */
  List<Parameter> inputsWithoutField(Class<?> type) {
    Set<String> fields = fields(type).map(Field::getName).collect(Collectors.toSet());
    return annotated(type).inputs().entrySet().stream()
        .filter(input -> !fields.contains(input.getKey()))
        .map(Map.Entry::getValue)
        .toList();
  }

  /** The getters the mapper writes a property of {@code type} by that has no field. */
  Collection<Method> getters(Class<?> type) {
    return annotated(type).getters().values();
  }

  /** The JDK's own types annotate nothing, and Jackson can't introspect them all. */
  private View annotated(Class<?> type) {
    return type.getClassLoader() == null ? View.NONE : views.computeIfAbsent(type, introspection);
  }

  private static Stream<Field> fields(Class<?> type) {
    return Stream.<Class<?>>iterate(type, Objects::nonNull, Class::getSuperclass)
        .flatMap(each -> Stream.of(each.getDeclaredFields()));
  }

  /** What Jackson calls the property {@code member} is; null for a method that isn't one. */
  private String propertyOf(MemberScope<?, ?> member) {
    if (member instanceof MethodScope method) {
      return viewOf(method).getters().entrySet().stream()
          .filter(getter -> getter.getValue().getName().equals(method.getDeclaredName()))
          .filter(_ -> method.getArgumentCount() == 0)
          .map(Map.Entry::getKey)
          .findFirst()
          .orElse(null);
    }
    return member.getDeclaredName();
  }

  private View viewOf(MemberScope<?, ?> member) {
    Class<?> owner = member.getDeclaringTypeMembers().mainTypeAndOverrides().get(0).getErasedType();
    return views.computeIfAbsent(owner, introspection);
  }

  private View read(Class<?> type) {
    DeserializationConfig config = mapper.deserializationConfig();
    BeanDescription description = reading(type);
    Set<String> ignored =
        config
            .getDefaultPropertyIgnorals(type, description.getClassInfo())
            .findIgnoredForDeserialization();
    Predicate<String> included = included(config, type, description);
    Map<String, String> names = new HashMap<>();
    Set<String> supplied = new HashSet<>();
    Set<String> enforced = new HashSet<>();
    Map<String, Parameter> inputs = new HashMap<>();
    List<BeanPropertyDefinition> properties = description.findProperties();
    // Among the properties too when it is a record's component. Known once they are collected.
    Set<String> unread = description.getIgnoredPropertyNames();
    for (BeanPropertyDefinition property : properties) {
      String name = property.getName();
      if (property.couldDeserialize()
          && !unread.contains(property.getInternalName())
          && !ignored.contains(name)
          && included.test(name)
          && !isBackReference(property)) {
        String field = property.getInternalName();
        names.put(field, name);
        AnnotatedParameter creator = property.getConstructorParameter();
        if (!injected(creator, config)) {
          supplied.add(field);
        }
        if (enforced(property, config)) {
          enforced.add(field);
        }
        inputs.put(field, input(property));
      }
    }
    return new View(names, supplied, enforced, nullable(type), inputs, Map.of());
  }

  private View write(Class<?> type) {
    SerializationConfig config = mapper.serializationConfig();
    BeanDescription description = writing(type);
    Set<String> ignored =
        config
            .getDefaultPropertyIgnorals(type, description.getClassInfo())
            .findIgnoredForSerialization();
    Predicate<String> included = included(config, type, description);
    Map<String, String> names = new HashMap<>();
    Set<String> always = new HashSet<>();
    Map<String, Method> getters = new HashMap<>();
    Set<String> fields = describedFields(type);
    for (BeanPropertyDefinition property : description.findProperties()) {
      String name = property.getName();
      if (property.couldSerialize()
          && !property.getAccessor().equals(description.findAnyGetter())
          && !ignored.contains(name)
          && included.test(name)
          && !isBackReference(property)) {
        String field = property.getInternalName();
        names.put(field, name);
        if (alwaysWritten(property, description, config)) {
          always.add(field);
        }
        if (property.hasGetter() && !fields.contains(field)) {
          getters.put(field, property.getGetter().getAnnotated());
        }
      }
    }
    return new View(
        names,
        always,
        Set.of(),
        nullable(type),
        Map.of(),
        writtenAsObject(type) ? getters : Map.of());
  }

  /** The names of the fields the generator describes, unless your own settings leave one out. */
  private static Set<String> describedFields(Class<?> type) {
    return fields(type)
        .filter(field -> (field.getModifiers() & (Modifier.STATIC | Modifier.TRANSIENT)) == 0)
        .map(Field::getName)
        .collect(Collectors.toSet());
  }

  /**
   * Whether the mapper writes {@code type} property by property. It has getters for a {@code Map}
   * and a type with a serializer of its own too, but doesn't use them.
   */
  private boolean writtenAsObject(Class<?> type) {
    AtomicBoolean object = new AtomicBoolean();
    mapper.acceptJsonFormatVisitor(
        type,
        new JsonFormatVisitorWrapper.Base() {
          @Override
          public JsonObjectFormatVisitor expectObjectFormat(JavaType described) {
            // A reference such as AtomicReference reports the type it holds.
            object.set(described.hasRawClass(type));
            return null;
          }
        });
    return object.get();
  }

  private BeanDescription reading(Class<?> type) {
    ClassIntrospector introspector = mapper.deserializationConfig().classIntrospectorInstance();
    JavaType javaType = mapper.getTypeFactory().constructType(type);
    return introspector.introspectForDeserialization(
        javaType, introspector.introspectClassAnnotations(javaType));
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
          case AnnotatedParameter creator -> Nullables.isMarkedNullable(declared(creator));
          case AnnotatedMethod accessor ->
              Nullables.isMarkedNullable(accessor.getAnnotated())
                  || Arrays.stream(accessor.getAnnotated().getParameters())
                      .anyMatch(Nullables::isMarkedNullable);
          default -> false;
        };
  }

  private static Parameter declared(AnnotatedParameter creator) {
    return ((Executable) creator.getOwner().getMember()).getParameters()[creator.getIndex()];
  }

  private static Parameter input(BeanPropertyDefinition property) {
    if (property.getConstructorParameter() != null) {
      return declared(property.getConstructorParameter());
    }
    AnnotatedMethod setter = property.getSetter();
    return setter == null ? null : setter.getAnnotated().getParameters()[0];
  }

  /** A {@code @JsonBackReference}, which the mapper sets itself and doesn't write. */
  private static boolean isBackReference(BeanPropertyDefinition property) {
    AnnotationIntrospector.ReferenceProperty reference = property.findReferenceType();
    return reference != null && reference.isBackReference();
  }

  /** Whether an inclusion list, when the type has one, has a property's name. */
  private static Predicate<String> included(
      MapperConfig<?> config, Class<?> type, BeanDescription description) {
    Set<String> included =
        config.getDefaultPropertyInclusions(type, description.getClassInfo()).getIncluded();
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
   * How a type's fields are read, or written, by field name.
   *
   * @param names the names the mapper uses for them; one it drops has none
   * @param supplied those read from the object, and not injected; or always written
   * @param enforced those the mapper refuses an object without
   * @param nullable those with an accessor or creator parameter marked {@code @Nullable}
   * @param inputs the creator's or setter's parameter each is read to, null for one read straight
   *     to its field
   * @param getters those the mapper writes the properties without a field by
   */
  private record View(
      Map<String, String> names,
      Set<String> supplied,
      Set<String> enforced,
      Set<String> nullable,
      Map<String, Parameter> inputs,
      Map<String, Method> getters) {

    private static final View NONE =
        new View(Map.of(), Set.of(), Set.of(), Set.of(), Map.of(), Map.of());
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
