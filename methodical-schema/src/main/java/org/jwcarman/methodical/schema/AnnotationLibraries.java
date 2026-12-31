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
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.util.List;
import java.util.stream.Stream;
import tools.jackson.databind.node.ObjectNode;

/** The registered libraries, asked as one. */
record AnnotationLibraries(List<AnnotationLibrary> libraries) implements AnnotationLibrary {

  /**
   * {@code registered}, after Jackson's own descriptions: they need no library, as the mapper knows
   * its annotations anyway, and one from a library replaces them.
   */
  static AnnotationLibraries of(List<AnnotationLibrary> registered) {
    return new AnnotationLibraries(
        Stream.concat(Stream.of(AnnotationLibraries::describeAsJackson), registered.stream())
            .toList());
  }

  private static void describeAsJackson(AnnotatedElement element, ObjectNode schema) {
    AnnotationHelper.resolveAnnotation(
            element, JsonPropertyDescription.class, AnnotationLibraries::holdsOthers)
        .ifPresent(description -> schema.put("description", description.value()));
  }

  private static boolean holdsOthers(Annotation annotation) {
    return annotation.annotationType().isAnnotationPresent(JacksonAnnotationsInside.class);
  }

  @Override
  public void describe(AnnotatedElement element, ObjectNode schema) {
    libraries.forEach(library -> library.describe(element, schema));
  }

  @Override
  public boolean requires(AnnotatedElement element) {
    return libraries.stream().anyMatch(library -> library.requires(element));
  }

  @Override
  public boolean refusesNull(AnnotatedElement element) {
    return libraries.stream().anyMatch(library -> library.refusesNull(element));
  }

  @Override
  public void undescribed(Annotation annotation) {
    libraries.forEach(library -> library.undescribed(annotation));
  }

  @Override
  public void configure(SchemaGeneratorConfigBuilder config) {
    libraries.forEach(library -> library.configure(config));
  }
}
