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

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.github.victools.jsonschema.generator.AnnotationHelper;
import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.List;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The registered libraries, asked as one, after Jackson's own description: it needs no library, as
 * the mapper knows its annotations anyway.
 */
record AnnotationLibraries(List<AnnotationLibrary> libraries, ObjectMapper mapper) {

  /**
   * Has each library write the keywords of {@code element}. Those of a field or its getter were
   * written as it was generated, so only what is missing is added to them.
   */
  void describe(AnnotatedElement element, ObjectNode schema) {
    if (element instanceof Field || element instanceof Method) {
      complete(element, schema);
    } else {
      write(element, schema);
    }
  }

  /**
   * Writes the {@code @JsonPropertyDescription} of {@code element}, whatever it is, and has each
   * library write its keywords. A library's description replaces Jackson's, as on a field.
   */
  void write(AnnotatedElement element, ObjectNode schema) {
    AnnotationHelper.resolveAnnotation(
            element, JsonPropertyDescription.class, AnnotationLibraries::holdsOthers)
        .ifPresent(description -> schema.put("description", description.value()));
    SchemaNodes.replacingBounds(
        schema, () -> libraries.forEach(library -> library.apply(element, schema, mapper)));
    complete(element, schema);
  }

  private static boolean holdsOthers(Annotation annotation) {
    return annotation.annotationType().isAnnotationPresent(JacksonAnnotationsInside.class);
  }

  /** Has each library add what is missing for {@code element}, and nothing else. */
  void complete(AnnotatedElement element, ObjectNode schema) {
    libraries.forEach(library -> library.complete(element, schema));
  }

  void undescribed(Annotation annotation) {
    libraries.forEach(library -> library.undescribed(annotation));
  }

  boolean refusesNull(AnnotatedElement element) {
    return libraries.stream().anyMatch(library -> library.refusesNull(element));
  }

  /** Whether {@code input}, which declares a property that is read, has it need a value. */
  boolean requires(AnnotatedElement input) {
    return input instanceof Parameter parameter
        ? libraries.stream().anyMatch(library -> library.requires(parameter))
        : refusesNull(input);
  }
}
