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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.introspect.ClassIntrospector;

/**
 * The name each field of a described type is read by, as the binding mapper's own introspection
 * gives it, so the mapper's naming strategy, {@code @JsonNaming}, {@code @JsonProperty} and mixins
 * all agree with binding. Adapted from clew.
 */
final class PropertyNames {

  private final ObjectMapper mapper;
  private final Map<Class<?>, Map<String, String>> names = new ConcurrentHashMap<>();

  PropertyNames(ObjectMapper mapper) {
    this.mapper = mapper;
  }

  /**
   * The name the mapper reads {@code field} by, or {@code null} to leave it to victools. For an
   * inherited field the subclass is introspected, so the subclass's own naming applies.
   */
  String nameOf(FieldScope field) {
    Class<?> owner = field.getDeclaringTypeMembers().mainTypeAndOverrides().get(0).getErasedType();
    return names.computeIfAbsent(owner, this::readNames).get(field.getDeclaredName());
  }

  private Map<String, String> readNames(Class<?> type) {
    ClassIntrospector introspector = mapper.deserializationConfig().classIntrospectorInstance();
    JavaType javaType = mapper.getTypeFactory().constructType(type);
    BeanDescription description =
        introspector.introspectForDeserialization(
            javaType, introspector.introspectClassAnnotations(javaType));
    Map<String, String> read = new HashMap<>();
    for (BeanPropertyDefinition property : description.findProperties()) {
      read.put(property.getInternalName(), property.getName());
    }
    return read;
  }
}
