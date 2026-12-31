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

import com.fasterxml.classmate.ResolvedType;
import com.github.victools.jsonschema.generator.CustomDefinition;
import com.github.victools.jsonschema.generator.CustomDefinition.AttributeInclusion;
import com.github.victools.jsonschema.generator.CustomDefinition.DefinitionType;
import com.github.victools.jsonschema.generator.CustomDefinitionProviderV2;
import com.github.victools.jsonschema.generator.SchemaGenerationContext;
import com.github.victools.jsonschema.generator.TypeAttributeOverrideV2;
import com.github.victools.jsonschema.generator.TypeScope;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Describes a type that has properties the generator doesn't find by itself, since it knows only
 * fields and getters: those the mapper reads to a setter or a creator's parameter, or with a
 * builder, that no field is named after, and, for a {@code @JsonUnwrapped} one, the properties of
 * its type, by the names the mapper gives them.
 *
 * <p>As the last definition provider, it only marks the schema of such a type. The schema is
 * written when its attributes are, since the generator knows the type by then: described any
 * earlier, a type that has itself in a property would never end.
 *
 * @param requireProperties whether to require each that isn't optional
 */
record AddedProperties(
    PropertyNames names,
    AnnotationLibraries annotations,
    UndescribedAnnotations undescribed,
    boolean requireProperties)
    implements CustomDefinitionProviderV2, TypeAttributeOverrideV2 {

  private static final String MARK = "org.jwcarman.methodical.schema.added";
  private static final String PROPERTIES = "properties";
  private static final String ADDITIONAL_PROPERTIES = "additionalProperties";
  private static final String REQUIRED = "required";

  @Override
  public CustomDefinition provideCustomSchemaDefinition(
      ResolvedType type, SchemaGenerationContext context) {
    if (names.onlyReadAsObject(type.getErasedType())) {
      // With what its annotations and your settings say of it, but nothing of what it is written
      // as.
      return new CustomDefinition(
          JsonNodeFactory.instance.objectNode().put("type", "object").put(MARK, true),
          DefinitionType.STANDARD,
          AttributeInclusion.YES);
    }
    return names.inputs(type).isEmpty() && names.unwrapped(type).isEmpty()
        ? null
        : new CustomDefinition(
            JsonNodeFactory.instance.objectNode().put(MARK, true),
            DefinitionType.STANDARD,
            AttributeInclusion.NO);
  }

  @Override
  public void overrideTypeAttributes(
      ObjectNode schema, TypeScope scope, SchemaGenerationContext context) {
    if (schema.remove(MARK) != null) {
      ResolvedType type = scope.getType();
      if (names.onlyReadAsObject(type.getErasedType())) {
        dropMapValues(schema);
      } else {
        schema.setAll(context.createStandardDefinition(type, this));
      }
      ObjectNode properties = schema.withObjectProperty(PROPERTIES);
      Set<String> required = new LinkedHashSet<>(namesIn(schema));
      for (PropertyNames.Input input : names.inputs(type)) {
        ObjectNode property = context.createStandardDefinitionReference(input.type(), null);
        TypeArguments.mark(input, property);
        properties.set(input.name(), property);
        if (isRequired(input)) {
          required.add(input.name());
        }
      }
      for (PropertyNames.Unwrapped property : names.unwrapped(type)) {
        undescribed.ofUnwrapped(type.getErasedType(), property.elements());
        required.addAll(unwrap(property, properties, context));
      }
      if (!required.isEmpty()) {
        required.forEach(schema.putArray(REQUIRED)::add);
      }
    }
  }

  /** Adds the properties of the type of {@code property}, and returns those that are required. */
  private static List<String> unwrap(
      PropertyNames.Unwrapped property, ObjectNode properties, SchemaGenerationContext context) {
    ObjectNode inner = context.createStandardDefinition(property.type(), null);
    inner
        .path(PROPERTIES)
        .forEachEntry((name, value) -> properties.set(property.nameOf(name), value));
    return property.optional() ? List.of() : namesIn(inner).stream().map(property::nameOf).toList();
  }

  /** Removes what {@code schema} says of the values of a map; that there can be none stays. */
  static void dropMapValues(ObjectNode schema) {
    if (schema.path(ADDITIONAL_PROPERTIES).isObject()) {
      schema.remove(ADDITIONAL_PROPERTIES);
    }
  }

  private boolean isRequired(PropertyNames.Input input) {
    return input.enforced()
        || input.elements().stream().anyMatch(annotations::requires)
        || requireProperties && input.expected();
  }

  private static List<String> namesIn(ObjectNode schema) {
    return schema.path(REQUIRED).valueStream().map(JsonNode::asString).toList();
  }
}
