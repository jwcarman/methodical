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
import com.github.victools.jsonschema.generator.CustomDefinitionProviderV2;
import com.github.victools.jsonschema.generator.SchemaGenerationContext;
import java.util.LinkedHashSet;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Describes a type with a {@code @JsonUnwrapped} property by the properties of that one's type, by
 * the names the mapper gives them, in place of the property itself.
 */
record UnwrappedProperties(PropertyNames names, UndescribedAnnotations undescribed)
    implements CustomDefinitionProviderV2 {

  private static final String PROPERTIES = "properties";
  private static final String REQUIRED = "required";

  @Override
  public CustomDefinition provideCustomSchemaDefinition(
      ResolvedType type, SchemaGenerationContext context) {
    var unwrapped = names.unwrapped(type);
    if (unwrapped.isEmpty()) {
      return null;
    }
    ObjectNode definition = context.createStandardDefinition(type, this);
    ObjectNode properties = definition.withObjectProperty(PROPERTIES);
    Set<String> required = new LinkedHashSet<>();
    definition.path(REQUIRED).forEach(name -> required.add(name.asString()));
    for (PropertyNames.Unwrapped property : unwrapped) {
      undescribed.ofUnwrapped(type.getErasedType(), property.elements());
      ObjectNode inner = context.createStandardDefinition(property.type(), null);
      inner
          .path(PROPERTIES)
          .forEachEntry((name, schema) -> properties.set(property.nameOf(name), schema));
      if (!property.optional()) {
        inner
            .path(REQUIRED)
            .valueStream()
            .map(JsonNode::asString)
            .map(property::nameOf)
            .forEach(required::add);
      }
    }
    if (!required.isEmpty()) {
      required.forEach(definition.putArray(REQUIRED)::add);
    }
    return new CustomDefinition(definition);
  }
}
