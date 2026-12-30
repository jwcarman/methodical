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
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.Nulls;
import com.github.victools.jsonschema.generator.FieldScope;
import java.lang.reflect.Executable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jwcarman.methodical.Nullables;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.introspect.AnnotatedParameter;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.introspect.ClassIntrospector;

/**
 * How the binding mapper reads each field of a described type, as its own introspection gives it:
 * the name it reads the field by, so the mapper's naming strategy, {@code @JsonNaming},
 * {@code @JsonProperty} and mixins all agree with binding; and whether it reads the field at all,
 * so a field it drops ({@code @JsonIgnoreProperties}, {@code @JsonIncludeProperties}, a config
 * override, or a getter alone with a name the setter doesn't share) is left out; and whether the
 * mapper refuses an object without it. Adapted from clew.
 */
final class PropertyNames {

  private static final Set<Class<?>> OPTIONALS =
      Set.of(Optional.class, OptionalInt.class, OptionalLong.class, OptionalDouble.class);

  private final ObjectMapper mapper;
  private final boolean refusesMissingPrimitive;
  private final Map<Class<?>, Reading> readings = new ConcurrentHashMap<>();

  PropertyNames(ObjectMapper mapper) {
    this.mapper = mapper;
    this.refusesMissingPrimitive = refusesMissingPrimitive(mapper);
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
   * The name the mapper reads {@code field} by, or {@code null} to leave it to victools. For an
   * inherited field the subclass is introspected, so the subclass's own naming applies.
   */
  String nameOf(FieldScope field) {
    return readingOf(field).names().get(field.getDeclaredName());
  }

  /** Whether the mapper drops {@code field} when it reads its type. */
  boolean droppedOnRead(FieldScope field) {
    return readingOf(field).dropped().contains(field.getDeclaredName());
  }

  /** Whether the mapper refuses an object without {@code field}. */
  boolean enforced(FieldScope field) {
    return readingOf(field).enforced().contains(field.getDeclaredName());
  }

  /**
   * Whether an object should have {@code field}: the mapper reads it from the object, and it is
   * neither an {@code Optional} of any kind nor {@link #nullable}.
   */
  boolean expected(FieldScope field) {
    return readingOf(field).supplied().contains(field.getDeclaredName())
        && !OPTIONALS.contains(field.getRawMember().getType())
        && !nullable(field);
  }

  /** Whether the field, or the creator parameter it is set by, is marked {@code @Nullable}. */
  boolean nullable(FieldScope field) {
    return Nullables.isMarkedNullable(field.getRawMember())
        || readingOf(field).nullable().contains(field.getDeclaredName());
  }

  private Reading readingOf(FieldScope field) {
    Class<?> owner = field.getDeclaringTypeMembers().mainTypeAndOverrides().get(0).getErasedType();
    return readings.computeIfAbsent(owner, this::read);
  }

  private Reading read(Class<?> type) {
    DeserializationConfig config = mapper.deserializationConfig();
    ClassIntrospector introspector = config.classIntrospectorInstance();
    JavaType javaType = mapper.getTypeFactory().constructType(type);
    BeanDescription description =
        introspector.introspectForDeserialization(
            javaType, introspector.introspectClassAnnotations(javaType));
    Set<String> ignored =
        config
            .getDefaultPropertyIgnorals(type, description.getClassInfo())
            .findIgnoredForDeserialization();
    // Null when there is no inclusion list: every property is included.
    Set<String> included =
        config.getDefaultPropertyInclusions(type, description.getClassInfo()).getIncluded();
    Map<String, String> names = new HashMap<>();
    // A getter and a setter with different names are two properties with one internal name: the
    // field is read while one it can be read by survives.
    Map<String, Boolean> kept = new HashMap<>();
    Set<String> supplied = new HashSet<>();
    Set<String> enforced = new HashSet<>();
    Set<String> nullable = new HashSet<>();
    for (BeanPropertyDefinition property : description.findProperties()) {
      if (property.couldDeserialize()) {
        String name = property.getName();
        String field = property.getInternalName();
        names.put(field, name);
        boolean keep = !ignored.contains(name) && (included == null || included.contains(name));
        kept.merge(field, keep, Boolean::logicalOr);
        AnnotatedParameter creator = property.getConstructorParameter();
        if (!injected(creator, config)) {
          supplied.add(field);
        }
        if (enforced(property, config)) {
          enforced.add(field);
        }
        if (markedNullable(creator)) {
          nullable.add(field);
        }
      }
    }
    Set<String> dropped = new HashSet<>(description.getIgnoredPropertyNames());
    kept.entrySet().removeIf(Map.Entry::getValue);
    dropped.addAll(kept.keySet());
    return new Reading(names, dropped, supplied, enforced, nullable);
  }

  /** Whether the application supplies the value ({@code @JacksonInject}) and not the caller. */
  private static boolean injected(AnnotatedParameter creator, DeserializationConfig config) {
    return creator != null
        && config.getAnnotationIntrospector().findInjectableValue(config, creator) != null;
  }

  private static boolean markedNullable(AnnotatedParameter creator) {
    if (creator == null) {
      return false;
    }
    Executable executable = (Executable) creator.getOwner().getMember();
    return Nullables.isMarkedNullable(executable.getParameters()[creator.getIndex()]);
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
   * How a type's fields are read, by field name.
   *
   * @param names the names they are read by
   * @param dropped those the mapper drops
   * @param supplied those read from the object, and not injected
   * @param enforced those the mapper refuses an object without
   * @param nullable those set by a creator parameter marked {@code @Nullable}
   */
  private record Reading(
      Map<String, String> names,
      Set<String> dropped,
      Set<String> supplied,
      Set<String> enforced,
      Set<String> nullable) {}

  /** What {@link #refusesMissingPrimitive} tries to read. */
  private record Primitive(int value) {

    /** Annotated so that a mapper that sees only annotated creators sees it. */
    @JsonCreator
    Primitive(@JsonProperty("value") int value) {
      this.value = value;
    }
  }
}
