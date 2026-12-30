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
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Jakarta Validation constraints as schema keywords, on method parameters, results and the fields
 * of the types described, and inside their types ({@code List<@Size(max = 4) String>}):
 * {@code @Size}, {@code @NotEmpty}, {@code @NotBlank}, {@code @Min}, {@code @Max},
 * {@code @DecimalMin}, {@code @DecimalMax}, {@code @Positive}, {@code @PositiveOrZero},
 * {@code @Negative}, {@code @NegativeOrZero}, {@code @Digits}, {@code @AssertTrue},
 * {@code @AssertFalse}, {@code @Pattern} and {@code @Email}, repeated ones included, and
 * constraints composed of these. A {@code @NotNull}, {@code @NotEmpty} or {@code @NotBlank} field
 * or parameter is required, as methodical-jakarta-validation enforces. Adapted from clew.
 *
 * <p>Any other constraint ({@code @Past}, or one with a validator of its own) is refused with an
 * {@link IllegalArgumentException}, and so is one where a schema has no place for it, such as a
 * wildcard's bound: nothing would enforce it. If something else does, use {@link
 * #enforcedElsewhere()}. A constraint on a field the mapper leaves out is not looked at.
 *
 * <p>Jakarta matches a regular expression against the whole value and JSON Schema finds one
 * anywhere in it, so {@code [a-z]+} is written {@code ^[a-z]+$}. The flags {@code CASE_INSENSITIVE}
 * and {@code DOTALL} are written into the expression; any other that has an effect is refused too.
 * {@code @Size} on a {@code byte[]} counts bytes, so it is written as the length of their base64
 * text.
 *
 * <p>Needs {@code jakarta.validation:jakarta.validation-api} on the class path.
 */
public final class JakartaValidationAnnotations implements AnnotationLibrary {

  private final boolean refusing;

  /**
   * Creates the library. Describing a type or a method fails for a constraint its schema can't
   * enforce, so that nobody takes it to be enforced.
   */
  public JakartaValidationAnnotations() {
    this(true);
  }

  private JakartaValidationAnnotations(boolean refusing) {
    this.refusing = refusing;
  }

  /**
   * The library for an application that has something else enforce its constraints, such as
   * methodical-jakarta-validation. A constraint the schema can't enforce is left out of it without
   * an error.
   *
   * @return the library
   */
  public static JakartaValidationAnnotations enforcedElsewhere() {
    return new JakartaValidationAnnotations(false);
  }

  /**
   * Has a field, or a getter without one, be required as a parameter with the same annotations is.
   */
  @Override
  public void register(SchemaGeneratorConfigBuilder config) {
    config
        .forFields()
        .withRequiredCheck(field ->
            needsValue(field.getRawMember())
                || Optional.ofNullable(field.findGetter())
                    .filter(getter -> needsValue(getter.getRawMember()))
                    .isPresent());
    config.forMethods().withRequiredCheck(getter -> needsValue(getter.getRawMember()));
  }

  /**
   * Whether the parameter carries {@code @NotNull}, {@code @NotEmpty} or {@code @NotBlank}. One of
   * type {@code Optional} is never required: it is empty without a value, which {@code @NotNull}
   * allows.
   */
  @Override
  public boolean requires(Parameter parameter) {
    return needsValue(parameter);
  }

  /**
   * Whether the element carries such an annotation, and is not an {@code Optional}. Nor is it a
   * {@code JsonNode}, which the mapper reads a {@code null} as one of.
   */
  @Override
  public boolean refusesNull(AnnotatedElement element) {
    return typeOf(element) != JsonNode.class && needsValue(element);
  }

  private static boolean needsValue(AnnotatedElement element) {
    return typeOf(element) != Optional.class
        && JakartaConstraints.of(element.getAnnotations()).stream()
            .anyMatch(JakartaConstraints::refusesNull);
  }

  private static Class<?> typeOf(AnnotatedElement element) {
    return switch (element) {
      case Parameter parameter -> parameter.getType();
      case Field field -> field.getType();
      case Method method -> method.getReturnType();
      case AnnotatedType annotated -> TypeArguments.rawType(annotated);
      default -> Object.class;
    };
  }

  /**
   * Writes the keywords of the element's constraints into {@code schema}.
   *
   * @throws IllegalArgumentException for a constraint with no keyword that enforces it on a value
   *     of this type, unless this library is {@link #enforcedElsewhere()}
   */
  @Override
  public void apply(AnnotatedElement element, ObjectNode schema, ObjectMapper mapper) {
    complete(element, schema);
  }

  /** Writes the keywords that are still missing, as {@link #apply} does. */
  @Override
  public void complete(AnnotatedElement element, ObjectNode schema) {
    for (Annotation constraint : JakartaConstraints.of(element.getAnnotations())) {
      try {
        if (!JakartaConstraints.write(constraint, schema)) {
          throw unenforced(constraint, "has no equivalent in the JSON Schema of this type");
        }
      } catch (IllegalArgumentException e) {
        refuse(e);
      }
    }
  }

  /**
   * Refuses a constraint.
   *
   * @throws IllegalArgumentException if {@code annotation} is a constraint, unless this library is
   *     {@link #enforcedElsewhere()}
   */
  @Override
  public void undescribed(Annotation annotation) {
    JakartaConstraints.of(annotation)
        .forEach(constraint ->
            refuse(unenforced(constraint, "is where a JSON Schema can't express it")));
  }

  private void refuse(IllegalArgumentException unenforced) {
    if (refusing) {
      throw unenforced;
    }
  }

  private static IllegalArgumentException unenforced(Annotation constraint, String reason) {
    return new IllegalArgumentException(
        ("@%s %s, so nothing would enforce it. Remove it, or register"
                + " JakartaValidationAnnotations.enforcedElsewhere() if something else enforces"
                + " your constraints")
            .formatted(constraint.annotationType().getSimpleName(), reason));
  }
}
