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
import java.lang.reflect.Parameter;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A library of annotations that add schema keywords, registered with {@link
 * MethodSchemas.Builder#annotations}. It adds them in two places: on the fields of the types
 * described, by registering a victools module, and on method parameters, which victools never sees
 * because it describes types.
 *
 * <p>methodical provides {@link JakartaValidationAnnotations} and {@link OpenApiAnnotations}.
 * Implement this for annotations of your own.
 */
public interface AnnotationLibrary {

  /**
   * Registers what the library adds for the fields of the types described, typically a victools
   * module. Called once, when {@link MethodSchemas.Builder#build()} runs.
   *
   * @param config the victools generator settings
   */
  void register(SchemaGeneratorConfigBuilder config);

  /**
   * Writes the keywords of the parameter's own annotations into its schema.
   *
   * @param parameter the method parameter
   * @param schema the parameter's schema; its {@code type}, when it states one, tells which
   *     keywords apply
   * @param mapper the mapper the schemas are built with, for turning annotation text into values
   */
  void apply(Parameter parameter, ObjectNode schema, ObjectMapper mapper);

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
}
