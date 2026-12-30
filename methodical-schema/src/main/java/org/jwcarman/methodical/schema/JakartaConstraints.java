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

import jakarta.validation.Constraint;
import jakarta.validation.OverridesAttribute;
import jakarta.validation.constraints.AssertFalse;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Finds Jakarta constraints, and writes each as the schema keywords that enforce it. */
final class JakartaConstraints {

  /**
   * A character that isn't whitespace to {@link Character#isWhitespace}, which is what {@code
   * NotBlank} goes by. {@code \S} means something else to each regular expression engine.
   */
  private static final String NOT_BLANK =
      "[^\\t-\\r\\x1c-\\x20\\u1680\\u2000-\\u2006\\u2008-\\u200a\\u2028\\u2029\\u205f\\u3000]";

  /** The most digits a JSON number is commonly held with: a longer one is refused as it is. */
  private static final int MOST_DIGITS = 308;

  /** Has a composed constraint hold when any one of its parts does. */
  private static final String COMPOSITION =
      "org.hibernate.validator.constraints.ConstraintComposition";

  private static final String STRING = "string";
  private static final String MINIMUM = "minimum";
  private static final String MAXIMUM = "maximum";
  private static final String EXCLUSIVE_MINIMUM = "exclusiveMinimum";
  private static final String EXCLUSIVE_MAXIMUM = "exclusiveMaximum";

  private JakartaConstraints() {}

  /**
   * The constraints among {@code annotations}: one that is repeated as each of its own, and one
   * composed of others as those, with itself too when they aren't all it checks. {@code @NotBlank}
   * is last, so that a {@code @Pattern} beside it is the schema's {@code pattern}.
   */
  static List<Annotation> of(Annotation... annotations) {
    return Arrays.stream(annotations)
        .flatMap(JakartaConstraints::expand)
        .distinct()
        .sorted(Comparator.comparing(NotBlank.class::isInstance))
        .toList();
  }

  private static Stream<Annotation> expand(Annotation annotation) {
    Class<? extends Annotation> type = annotation.annotationType();
    Constraint constraint = type.getAnnotation(Constraint.class);
    if (constraint == null) {
      return repeated(annotation).flatMap(JakartaConstraints::expand);
    }
    List<Annotation> parts =
        Arrays.stream(type.getAnnotations()).flatMap(JakartaConstraints::expand).toList();
    if (parts.isEmpty() || changesItsParts(type)) {
      return Stream.of(annotation);
    }
    return constraint.validatedBy().length == 0
        ? parts.stream()
        : Stream.concat(parts.stream(), Stream.of(annotation));
  }

  /** What a constraint's container holds, such as {@code @Pattern.List}; else nothing. */
  private static Stream<Annotation> repeated(Annotation annotation) {
    try {
      Method held = annotation.annotationType().getMethod("value");
      held.trySetAccessible();
      Object value = held.invoke(annotation);
      return value instanceof Annotation[] constraints
              && constraints.getClass().getComponentType().isAnnotationPresent(Constraint.class)
          ? Arrays.stream(constraints)
          : Stream.empty();
    } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException _) {
      return Stream.empty();
    }
  }

  /** Whether a composed constraint's parts, as they are written on it, aren't what it checks. */
  private static boolean changesItsParts(Class<? extends Annotation> type) {
    return Arrays.stream(type.getAnnotations())
            .anyMatch(meta -> COMPOSITION.equals(meta.annotationType().getName()))
        || Arrays.stream(type.getDeclaredMethods())
            .anyMatch(
                attribute -> attribute.getAnnotationsByType(OverridesAttribute.class).length > 0);
  }

  /** Whether {@code constraint} refuses {@code null}. */
  static boolean refusesNull(Annotation constraint) {
    return constraint instanceof NotNull
        || constraint instanceof NotEmpty
        || constraint instanceof NotBlank;
  }

  /**
   * Has {@code schema} enforce {@code constraint}, writing nothing it enforces already. That a
   * constraint refuses {@code null} is for the caller to see to.
   *
   * @return whether it could: false when no keyword says it, or none that fits the schema's type
   * @throws IllegalArgumentException for a regular expression JSON Schema has no equivalent of
   */
  static boolean write(Annotation constraint, ObjectNode schema) {
    return switch (constraint) {
      case NotNull _ -> true;
      case NotEmpty _ -> size(schema, 1, Integer.MAX_VALUE);
      case NotBlank _ -> notBlank(schema);
      case Size size -> size(schema, size.min(), size.max());
      case Min min -> lower(schema, MINIMUM, BigDecimal.valueOf(min.value()));
      case Max max -> upper(schema, MAXIMUM, BigDecimal.valueOf(max.value()));
      case DecimalMin min ->
          lower(schema, min.inclusive() ? MINIMUM : EXCLUSIVE_MINIMUM, new BigDecimal(min.value()));
      case DecimalMax max ->
          upper(schema, max.inclusive() ? MAXIMUM : EXCLUSIVE_MAXIMUM, new BigDecimal(max.value()));
      case Positive _ -> lower(schema, EXCLUSIVE_MINIMUM, BigDecimal.ZERO);
      case PositiveOrZero _ -> lower(schema, MINIMUM, BigDecimal.ZERO);
      case Negative _ -> upper(schema, EXCLUSIVE_MAXIMUM, BigDecimal.ZERO);
      case NegativeOrZero _ -> upper(schema, MAXIMUM, BigDecimal.ZERO);
      case Digits digits -> digits(schema, digits.integer(), digits.fraction());
      case AssertTrue _ -> only(schema, true);
      case AssertFalse _ -> only(schema, false);
      case Pattern pattern -> pattern(schema, JakartaPatterns.of(pattern, null));
      case Email email -> email(schema, JakartaPatterns.of(null, email));
      default -> false;
    };
  }

  private static boolean isNumber(ObjectNode schema) {
    String type = SchemaNodes.typeOf(schema);
    return "integer".equals(type) || "number".equals(type);
  }

  private static boolean isString(ObjectNode schema) {
    return STRING.equals(SchemaNodes.typeOf(schema));
  }

  private static boolean lower(ObjectNode schema, String keyword, BigDecimal value) {
    boolean number = isNumber(schema);
    if (number) {
      atLeast(schema, keyword, value);
    }
    return number;
  }

  private static boolean upper(ObjectNode schema, String keyword, BigDecimal value) {
    boolean number = isNumber(schema);
    if (number) {
      atMost(schema, keyword, value);
    }
    return number;
  }

  /** Writes a lower bound, or keeps the tighter one the schema has. */
  private static void atLeast(ObjectNode schema, String keyword, BigDecimal value) {
    JsonNode existing = schema.path(keyword);
    schema.put(keyword, existing.isNumber() ? existing.decimalValue().max(value) : value);
  }

  /** Writes an upper bound, or keeps the tighter one the schema has. */
  private static void atMost(ObjectNode schema, String keyword, BigDecimal value) {
    JsonNode existing = schema.path(keyword);
    schema.put(keyword, existing.isNumber() ? existing.decimalValue().min(value) : value);
  }

  /** The number of characters, items or properties; of bytes, where the text is their base64. */
  private static boolean size(ObjectNode schema, int min, int max) {
    String things =
        switch (SchemaNodes.typeOf(schema)) {
          case STRING -> "Length";
          case "array" -> "Items";
          case "object" -> "Properties";
          case null, default -> null;
        };
    // An object that states its properties is a bean, which has no size.
    if (things == null || schema.has("properties")) {
      return false;
    }
    boolean base64 = "base64".equals(schema.path("contentEncoding").asString(""));
    int fewest = base64 ? fewestCharacters(min) : min;
    int most = base64 ? mostCharacters(max) : max;
    if (fewest > 0) {
      atLeast(schema, "min" + things, BigDecimal.valueOf(fewest));
    }
    if (most < Integer.MAX_VALUE) {
      atMost(schema, "max" + things, BigDecimal.valueOf(most));
    }
    return true;
  }

  /** The fewest base64 characters {@code bytes} bytes take: those without padding. */
  private static int fewestCharacters(int bytes) {
    return Math.clamp(Math.ceilDiv(4L * bytes, 3), 0, Integer.MAX_VALUE);
  }

  /** The most base64 characters {@code bytes} bytes take: those with padding. */
  private static int mostCharacters(int bytes) {
    return Math.clamp(4L * Math.ceilDiv(bytes, 3), 0, Integer.MAX_VALUE);
  }

  private static boolean digits(ObjectNode schema, int integer, int fraction) {
    if (!isNumber(schema)) {
      return false;
    }
    if (integer <= MOST_DIGITS) {
      BigDecimal limit = new BigDecimal(BigInteger.TEN.pow(integer));
      atLeast(schema, EXCLUSIVE_MINIMUM, limit.negate());
      atMost(schema, EXCLUSIVE_MAXIMUM, limit);
    }
    if (fraction <= MOST_DIGITS && !"integer".equals(SchemaNodes.typeOf(schema))) {
      require(schema, "multipleOf", schema.numberNode(BigDecimal.ONE.movePointLeft(fraction)));
    }
    return true;
  }

  private static boolean only(ObjectNode schema, boolean value) {
    if (!"boolean".equals(SchemaNodes.typeOf(schema))) {
      return false;
    }
    if (schema.path("type").isArray()) {
      // Its type admits null, which const would refuse.
      schema.putArray("enum").add(value).addNull();
    } else {
      schema.put("const", value);
    }
    return true;
  }

  private static boolean notBlank(ObjectNode schema) {
    if (isString(schema)) {
      size(schema, 1, Integer.MAX_VALUE);
    }
    return pattern(schema, NOT_BLANK);
  }

  private static boolean email(ObjectNode schema, String regexp) {
    boolean string = isString(schema);
    if (string) {
      schema.put("format", "email");
    }
    if (string && regexp != null) {
      pattern(schema, regexp);
    }
    return string;
  }

  private static boolean pattern(ObjectNode schema, String regexp) {
    boolean string = isString(schema);
    if (string) {
      require(schema, "pattern", schema.stringNode(regexp));
    }
    return string;
  }

  /** Adds a keyword a schema has once: under {@code allOf} when it has another value of it. */
  private static void require(ObjectNode schema, String keyword, JsonNode value) {
    if (!schema.has(keyword)) {
      schema.set(keyword, value);
    }
    boolean required =
        schema.get(keyword).equals(value)
            || schema.path("allOf").valueStream().anyMatch(all -> value.equals(all.get(keyword)));
    if (!required) {
      ArrayNode all = schema.withArray("allOf");
      all.addObject().set(keyword, value);
    }
  }
}
