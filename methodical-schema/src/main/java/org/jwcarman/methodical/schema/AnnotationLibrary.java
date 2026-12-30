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

import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Parameter;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A library of annotations that add schema keywords, registered with {@link
 * JsonSchemas.Builder#annotations}. It adds them in two places: on the fields of the types
 * described, by registering a victools module, and on method parameters, which victools never sees
 * because it describes types.
 *
 * <p>methodical provides {@link JakartaValidationAnnotations} and {@link OpenApiAnnotations}.
 * Implement this for annotations of your own.
 */
public interface AnnotationLibrary {

  /**
   * Registers what the library adds for the fields of the types described, typically a victools
   * module. A property that the mapper writes by a getter without a field is configured with {@code
   * config.forMethods()}, any other with {@code config.forFields()}. Called twice when {@link
   * JsonSchemas.Builder#build()} runs: for the settings that describe what the mapper reads, and
   * for those that describe what it writes.
   *
   * @param config the victools generator settings
   */
  void register(SchemaGeneratorConfigBuilder config);

  /**
   * Writes the keywords of the element's own annotations into the schema of the value it declares.
   * Called with each {@link Parameter}, and the getter of a property the mapper reads to one when
   * no field has its name, and then with each {@link java.lang.reflect.AnnotatedType AnnotatedType}
   * written inside its type: the elements of a collection, the keys and values of a map, and what
   * an {@code Optional} holds. So for {@code List<@Size(max = 4) String> tags} it is called with
   * {@code tags} and the list's schema, then with {@code @Size(max = 4) String} and the schema of
   * an item.
   *
   * @param element the parameter, the getter, or a type inside the type of one
   * @param schema the value's schema; its {@code type}, when it states one, tells which keywords
   *     apply
   * @param mapper the mapper the schemas are built with, for turning annotation text into values
   * @throws IllegalArgumentException if an annotation says something a schema cannot
   */
  void apply(AnnotatedElement element, ObjectNode schema, ObjectMapper mapper);

  /**
   * Whether the parameter's own annotations require a value, which puts it in the schema's {@code
   * required} list. Only claim this for annotations something enforces. The default is {@code
   * false}.
   *
   * @param parameter the method parameter
   * @return whether a value is required
   */
  default boolean requires(Parameter parameter) {
    return false;
  }

  /**
   * Whether an annotation of this library refuses {@code null} for a parameter or field, as
   * Jakarta's {@code @NotNull} does. It then isn't described as admitting {@code null}, even when
   * it is marked {@code @Nullable} too.
   *
   * @param element the parameter, the field, the field's getter, or a type inside the type of one
   * @return whether {@code null} is refused; {@code false} by default
   */
  default boolean refusesNull(AnnotatedElement element) {
    return false;
  }

  /**
   * Called with each element once every library has written its keywords, to add what this library
   * still finds missing, or to refuse an annotation the schema doesn't enforce. Unlike {@link
   * #apply}, it is also called with each field described, and its getter. It does nothing by
   * default.
   *
   * @param element the method parameter, the field, the field's getter, or a type inside the type
   *     of one of these
   * @param schema the value's schema
   * @throws IllegalArgumentException to refuse an annotation, saying which and why
   */
  default void complete(AnnotatedElement element, ObjectNode schema) {
    // Nothing is missing unless a library says so.
  }

  /**
   * Called with each annotation written where the schema has no place for what it says: on a class
   * as a whole, an array's elements, a wildcard's bound, or a type argument of anything but a
   * collection, a map or an {@code Optional}. A library can refuse one of its own, so that nobody
   * takes it to be enforced. It does nothing by default.
   *
   * @param annotation the annotation, of any library
   * @throws IllegalArgumentException to refuse the annotation, saying which and why
   */
  default void undescribed(Annotation annotation) {
    // An annotation is no concern of the schema unless a library says so.
  }
}
