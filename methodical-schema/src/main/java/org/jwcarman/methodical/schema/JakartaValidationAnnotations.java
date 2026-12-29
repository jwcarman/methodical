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
import java.lang.reflect.Parameter;
import java.math.BigDecimal;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Jakarta Validation constraints as schema keywords: {@code @Size}, {@code @NotEmpty}, {@code
 * NotBlank}, {@code @Min}, {@code @Max}, {@code @DecimalMin}, {@code @DecimalMax}, {@code
 * Positive}, {@code @PositiveOrZero}, {@code @Negative}, {@code @NegativeOrZero}, {@code @Pattern}
 * and {@code @Email}. On the fields of the types described, victools' own Jakarta module writes
 * them; on a method parameter, which victools never sees, this class writes the same ones. A
 * {@code @NotNull}, {@code @NotEmpty} or {@code @NotBlank} field or parameter is required, as
 * methodical-jakarta-validation enforces. Adapted from clew.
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
   * victools' own module, for the fields of the types described; a {@code @NotNull}, {@code
   * NotEmpty} or {@code @NotBlank} field is required there, as such a parameter is here.
   */
  @Override
  public void register(SchemaGeneratorConfigBuilder config) {
    config.with(
        new JakartaValidationModule(
            JakartaValidationOption.INCLUDE_PATTERN_EXPRESSIONS,
            JakartaValidationOption.NOT_NULLABLE_FIELD_IS_REQUIRED,
            JakartaValidationOption.NOT_NULLABLE_METHOD_IS_REQUIRED));
  }

  /** Whether the parameter carries {@code @NotNull}, {@code @NotEmpty} or {@code @NotBlank}. */
  @Override
  public boolean requires(Parameter parameter) {
    return parameter.isAnnotationPresent(NotNull.class)
        || parameter.isAnnotationPresent(NotEmpty.class)
        || parameter.isAnnotationPresent(NotBlank.class);
  }

  /** Writes the keywords of the parameter's constraints into {@code schema}. */
  @Override
  public void apply(Parameter parameter, ObjectNode schema, ObjectMapper mapper) {
    String type = SchemaNodes.typeOf(schema);
    int minimumSize = 0;
    int maximumSize = Integer.MAX_VALUE;
    boolean notEmpty = false;
    Pattern pattern = null;
    Email email = null;
    for (Annotation annotation : parameter.getAnnotations()) {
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
      putPattern(schema, pattern, email);
    }
    if (type != null) {
      putLength(schema, type, minimumLength(minimumSize, notEmpty), maximumSize);
    }
  }

  /** A positive {@code @Size} minimum, else the one non-emptiness implies, as victools has it. */
  private static int minimumLength(int minimumSize, boolean notEmpty) {
    if (minimumSize > 0) {
      return minimumSize;
    }
    return notEmpty ? 1 : 0;
  }

  /** As victools' module: the {@code @Pattern}, else a non-default {@code @Email(regexp)}. */
  private static void putPattern(ObjectNode schema, Pattern pattern, Email email) {
    if (pattern != null) {
      schema.put("pattern", pattern.regexp());
    } else if (email != null && !".*".equals(email.regexp())) {
      schema.put("pattern", email.regexp());
    }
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
