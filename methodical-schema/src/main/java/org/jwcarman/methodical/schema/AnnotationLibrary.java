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
import tools.jackson.databind.node.ObjectNode;

/**
 * A library of annotations that add schema keywords, registered with {@link
 * JsonSchemas.Builder#annotations}. methodical provides {@link JakartaValidationAnnotations} and
 * {@link OpenApiAnnotations}. Implement this for annotations of your own; a lambda will often do:
 *
 * <pre>{@code
 * JsonSchemas.builder(mapper)
 *     .annotations((element, schema) -> {
 *       Unit unit = element.getAnnotation(Unit.class);
 *       if (unit != null) {
 *         schema.put("x-unit", unit.value());
 *       }
 *     })
 *     .build();
 * }</pre>
 */
@FunctionalInterface
public interface AnnotationLibrary {

  /**
   * Writes the keywords of the element's own annotations into the schema of the value it declares.
   * Called with everything that declares a value described:
   *
   * <ul>
   *   <li>a method parameter, and a method for its result;
   *   <li>what declares a property: its field, its getter, and the parameter of a creator or setter
   *       that it is read to;
   *   <li>each {@link java.lang.reflect.AnnotatedType AnnotatedType} written inside the type of one
   *       of these: the elements of a collection, the keys and values of a map, and what an {@code
   *       Optional} holds. For {@code List<@Size(max = 4) String> tags} it is called with {@code
   *       tags} and the list's schema, and with {@code @Size(max = 4) String} and that of an item.
   * </ul>
   *
   * <p>When several elements declare one property, this is called with each of them and the same
   * schema: with the parameter first, then the getter, then the field. For a property without a
   * field, the getter is first and the parameter last. So replace a keyword that says something,
   * such as {@code title}, and what the last one says is what stays. Of two that limit the value,
   * keep the tighter: every limit holds. The schema can have keywords of the value's type and of
   * the libraries registered before this one too.
   *
   * <p>It isn't called for a value that is not in the JSON, such as a property marked {@code
   * JsonUnwrapped}, whose annotations go to {@link #undescribed}.
   *
   * @param element the parameter, method or field, or a type inside the type of one
   * @param schema the value's schema; its {@code type}, when it states one, tells which keywords
   *     apply
   * @throws IllegalArgumentException to refuse an annotation, saying which and why
   */
  void describe(AnnotatedElement element, ObjectNode schema);

  /**
   * Whether the element's own annotations require a value, which puts the parameter or property in
   * the {@code required} list. Only claim this for annotations something enforces.
   *
   * @param element the method parameter, or what declares a property, as for {@link #describe}
   * @return whether a value is required; {@code false} by default
   */
  default boolean requires(AnnotatedElement element) {
    return false;
  }

  /**
   * Whether the element's own annotations refuse {@code null}, as Jakarta's {@code @NotNull} does.
   * It then isn't described as admitting {@code null}, even when it is marked {@code @Nullable}
   * too.
   *
   * @param element as for {@link #describe}
   * @return whether {@code null} is refused; {@code false} by default
   */
  default boolean refusesNull(AnnotatedElement element) {
    return false;
  }

  /**
   * Called with each annotation written where the schema has no place for what it says: on a class
   * as a whole, a field or getter whose value isn't in the JSON, an array's elements, a wildcard's
   * bound, or a type argument of anything but a collection, a map or an {@code Optional}. A library
   * can refuse one of its own, so that nobody takes it to be enforced. It does nothing by default.
   *
   * @param annotation the annotation, of any library
   * @throws IllegalArgumentException to refuse the annotation, saying which and why
   */
  default void undescribed(Annotation annotation) {
    // An annotation is no concern of the schema unless a library says so.
  }

  /**
   * Changes the settings of the generator, for what {@link #describe} can't do, such as leaving a
   * property out. The generator is done before {@link #describe} is called, so what is set here
   * doesn't see what that writes. Called twice when {@link JsonSchemas.Builder#build()} runs: for
   * the settings that describe what the mapper reads, and for those that describe what it writes.
   * It does nothing by default.
   *
   * @param config the victools generator settings
   */
  default void configure(SchemaGeneratorConfigBuilder config) {
    // Most libraries need nothing of the generator.
  }
}
