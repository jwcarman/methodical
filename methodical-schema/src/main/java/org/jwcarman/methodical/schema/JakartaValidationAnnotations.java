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

import com.github.victools.jsonschema.generator.MemberScope;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationOption;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Negative;
import jakarta.validation.constraints.NegativeOrZero;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.Function;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Jakarta Validation constraints as schema keywords: {@code @Size}, {@code @NotEmpty}, {@code
 * NotBlank}, {@code @Min}, {@code @Max}, {@code @DecimalMin}, {@code @DecimalMax}, {@code
 * Positive}, {@code @PositiveOrZero}, {@code @Negative}, {@code @NegativeOrZero}, {@code @Pattern}
 * and {@code @Email}. On the fields of the types described, victools' own Jakarta module writes
 * them; on a method parameter and inside a type ({@code List<@Size(max = 4) String>}), which
 * victools doesn't see, this class writes the same ones. A {@code @NotNull}, {@code @NotEmpty} or
 * {@code @NotBlank} field or parameter is required, as methodical-jakarta-validation enforces.
 * Adapted from clew.
 *
 * <p>Jakarta matches a regular expression against the whole value and JSON Schema finds one
 * anywhere in it, so {@code [a-z]+} is written {@code ^[a-z]+$}. The flags {@code CASE_INSENSITIVE}
 * and {@code DOTALL} are written into the expression; any other that has an effect is refused with
 * an {@link IllegalArgumentException}, since JSON Schema has no equivalent. {@code @Size} on a
 * {@code byte[]} counts bytes, so it is written as the length of their base64 text.
 *
 * <p>Needs {@code jakarta.validation:jakarta.validation-api} and {@code
 * com.github.victools:jsonschema-module-jakarta-validation} on the class path.
 */
public final class JakartaValidationAnnotations implements AnnotationLibrary {

  private static final String STRING = "string";

  /** Creates the library. */
  public JakartaValidationAnnotations() {
    // Nothing to set up.
  }

  /**
   * victools' own module, for the fields of the types described, with its patterns made to match
   * the whole value; a {@code @NotNull}, {@code @NotEmpty} or {@code @NotBlank} field is required
   * there, as such a parameter is here.
   */
  @Override
  public void register(SchemaGeneratorConfigBuilder config) {
    config.with(
        new JakartaValidationModule(
            JakartaValidationOption.INCLUDE_PATTERN_EXPRESSIONS,
            JakartaValidationOption.NOT_NULLABLE_FIELD_IS_REQUIRED,
            JakartaValidationOption.NOT_NULLABLE_METHOD_IS_REQUIRED) {
          @Override
          protected String resolveStringPattern(MemberScope<?, ?> member) {
            if (super.resolveStringPattern(member) == null) {
              return null;
            }
            return JakartaPatterns.of(
                getAnnotationFromFieldOrGetter(member, Pattern.class, Pattern::groups),
                getAnnotationFromFieldOrGetter(member, Email.class, Email::groups));
          }

          /**
           * An Optional is only seen as what it holds, and the generator would give that the
           * constraints of what it holds in turn. {@link TypeArguments} writes the right ones.
           */
          @Override
          protected <A extends Annotation> A getAnnotationFromFieldOrGetter(
              MemberScope<?, ?> member, Class<A> type, Function<A, Class<?>[]> groups) {
            return member.getDeclaredType().getErasedType() == Optional.class
                ? null
                : super.getAnnotationFromFieldOrGetter(member, type, groups);
          }

          @Override
          protected Integer resolveArrayMinItems(MemberScope<?, ?> member) {
            return isText(member) ? null : super.resolveArrayMinItems(member);
          }

          @Override
          protected Integer resolveArrayMaxItems(MemberScope<?, ?> member) {
            return isText(member) ? null : super.resolveArrayMaxItems(member);
          }

          @Override
          protected Integer resolveStringMinLength(MemberScope<?, ?> member) {
            Integer items = isText(member) ? super.resolveArrayMinItems(member) : null;
            if (items == null) {
              return super.resolveStringMinLength(member);
            }
            return isBase64(member) ? Integer.valueOf(fewestCharacters(items)) : items;
          }

          @Override
          protected Integer resolveStringMaxLength(MemberScope<?, ?> member) {
            Integer items = isText(member) ? super.resolveArrayMaxItems(member) : null;
            if (items == null) {
              return super.resolveStringMaxLength(member);
            }
            int characters = isBase64(member) ? mostCharacters(items) : items;
            return characters == Integer.MAX_VALUE ? null : characters;
          }
        });
  }

  /** An array the mapper reads from one string, and so is described as one. */
  private static boolean isText(MemberScope<?, ?> member) {
    return isBase64(member) || member.getType().getErasedType() == char[].class;
  }

  private static boolean isBase64(MemberScope<?, ?> member) {
    return member.getType().getErasedType() == byte[].class;
  }

  /**
   * Whether the parameter carries {@code @NotNull}, {@code @NotEmpty} or {@code @NotBlank}. One of
   * type {@code Optional} is never required: it is empty without a value, which {@code @NotNull}
   * allows.
   */
  @Override
  public boolean requires(Parameter parameter) {
    return refusesNull(parameter);
  }

  /** Whether the element carries such an annotation, and is not an {@code Optional}. */
  @Override
  public boolean refusesNull(AnnotatedElement element) {
    Class<?> type =
        switch (element) {
          case Parameter parameter -> parameter.getType();
          case Field field -> field.getType();
          case Method method -> method.getReturnType();
          default -> null;
        };
    return type != Optional.class
        && (element.isAnnotationPresent(NotNull.class)
            || element.isAnnotationPresent(NotEmpty.class)
            || element.isAnnotationPresent(NotBlank.class));
  }

  /** Writes the keywords of the element's constraints into {@code schema}. */
  @Override
  public void apply(AnnotatedElement element, ObjectNode schema, ObjectMapper mapper) {
    String type = SchemaNodes.typeOf(schema);
    int minimumSize = 0;
    int maximumSize = Integer.MAX_VALUE;
    boolean notEmpty = false;
    Pattern pattern = null;
    Email email = null;
    for (Annotation annotation : element.getAnnotations()) {
      switch (annotation) {
        case NotBlank _ -> notEmpty = STRING.equals(type);
        case NotEmpty _ -> notEmpty = true;
        case Size size -> {
          minimumSize = size.min();
          maximumSize = size.max();
        }
        case Min min -> schema.put("minimum", BigDecimal.valueOf(min.value()));
        case Max max -> schema.put("maximum", BigDecimal.valueOf(max.value()));
        case DecimalMin min ->
            schema.put(
                min.inclusive() ? "minimum" : "exclusiveMinimum", new BigDecimal(min.value()));
        case DecimalMax max ->
            schema.put(
                max.inclusive() ? "maximum" : "exclusiveMaximum", new BigDecimal(max.value()));
        case Positive _ -> schema.put("exclusiveMinimum", BigDecimal.ZERO);
        case PositiveOrZero _ -> schema.put("minimum", BigDecimal.ZERO);
        case Negative _ -> schema.put("exclusiveMaximum", BigDecimal.ZERO);
        case NegativeOrZero _ -> schema.put("maximum", BigDecimal.ZERO);
        case Pattern found -> pattern = found;
        case Email found -> {
          schema.put("format", "email");
          email = found;
        }
        default -> {
          // Not a constraint that has a keyword.
        }
      }
    }
    if (STRING.equals(type)) {
      putPattern(schema, JakartaPatterns.of(pattern, email));
    }
    if (type != null) {
      int minimum = minimumLength(minimumSize, notEmpty);
      if ("base64".equals(schema.path("contentEncoding").asString())) {
        putLength(schema, type, fewestCharacters(minimum), mostCharacters(maximumSize));
      } else {
        putLength(schema, type, minimum, maximumSize);
      }
    }
  }

  private static void putPattern(ObjectNode schema, String regexp) {
    if (regexp != null) {
      schema.put("pattern", regexp);
    }
  }

  /** A positive {@code @Size} minimum, else the one non-emptiness implies, as victools has it. */
  private static int minimumLength(int minimumSize, boolean notEmpty) {
    if (minimumSize > 0) {
      return minimumSize;
    }
    return notEmpty ? 1 : 0;
  }

  /** The fewest base64 characters {@code bytes} bytes take: those without padding. */
  private static int fewestCharacters(int bytes) {
    return Math.clamp(Math.ceilDiv(4L * bytes, 3), 0, Integer.MAX_VALUE);
  }

  /**
   * The most base64 characters {@code bytes} bytes take: those with padding, which come in fours,
   * so a byte or two more can pass. {@link Integer#MAX_VALUE} is no limit.
   */
  private static int mostCharacters(int bytes) {
    return Math.clamp(4L * Math.ceilDiv(bytes, 3), 0, Integer.MAX_VALUE);
  }

  /** Writes the limits on the value's size: characters, items or properties, by its type. */
  private static void putLength(ObjectNode schema, String type, int minimum, int maximum) {
    String unit =
        switch (type) {
          case "array" -> "Items";
          case "object" -> "Properties";
          default -> "Length";
        };
    if (minimum > 0) {
      schema.put("min" + unit, minimum);
    }
    if (maximum != Integer.MAX_VALUE) {
      schema.put("max" + unit, maximum);
    }
  }
}
