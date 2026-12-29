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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.introspect.ClassIntrospector;

/**
 * How the binding mapper reads each field of a described type, as its own introspection gives it:
 * the name it reads the field by, so the mapper's naming strategy, {@code @JsonNaming},
 * {@code @JsonProperty} and mixins all agree with binding; and whether it reads the field at all,
 * so a field it drops ({@code @JsonIgnoreProperties}, {@code @JsonIncludeProperties}, a config
 * override, or a getter alone with a name the setter doesn't share) is left out. Adapted from clew.
 */
final class PropertyNames {

  private final ObjectMapper mapper;
  private final Map<Class<?>, Reading> readings = new ConcurrentHashMap<>();

  PropertyNames(ObjectMapper mapper) {
    this.mapper = mapper;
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
    for (BeanPropertyDefinition property : description.findProperties()) {
      if (property.couldDeserialize()) {
        String name = property.getName();
        names.put(property.getInternalName(), name);
        boolean keep = !ignored.contains(name) && (included == null || included.contains(name));
        kept.merge(property.getInternalName(), keep, Boolean::logicalOr);
      }
    }
    Set<String> dropped = new HashSet<>(description.getIgnoredPropertyNames());
    kept.forEach((internalName, keep) -> {
      if (!keep) {
        dropped.add(internalName);
      }
    });
    return new Reading(Map.copyOf(names), Set.copyOf(dropped));
  }

  /** The names a type's fields are read by, and the fields the mapper drops, by field name. */
  private record Reading(Map<String, String> names, Set<String> dropped) {}
}
