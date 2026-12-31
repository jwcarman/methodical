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

import com.github.victools.jsonschema.generator.SchemaKeyword;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.jsonFormatVisitors.JsonBooleanFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonFormatVisitorWrapper;
import tools.jackson.databind.jsonFormatVisitors.JsonIntegerFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonNumberFormatVisitor;
import tools.jackson.databind.jsonFormatVisitors.JsonStringFormatVisitor;

/** Records the scalar type a serializer reports, or null when it reports another. */
final class ScalarShape extends JsonFormatVisitorWrapper.Base {

  private SchemaKeyword scalar;

  /**
   * Creates one for a serializer to report to.
   *
   * @param context what some serializers of a date need to tell how they write it, or null
   */
  ScalarShape(SerializationContext context) {
    super(context);
  }

  /** The scalar type {@code mapper} writes {@code type} as, or null when it writes another. */
  static SchemaKeyword of(Class<?> type, ObjectMapper mapper) {
    ScalarShape shape = new ScalarShape(null);
    mapper.acceptJsonFormatVisitor(type, shape);
    return shape.scalar();
  }

  SchemaKeyword scalar() {
    return scalar;
  }

  @Override
  public JsonStringFormatVisitor expectStringFormat(JavaType type) {
    scalar = SchemaKeyword.TAG_TYPE_STRING;
    return null;
  }

  @Override
  public JsonIntegerFormatVisitor expectIntegerFormat(JavaType type) {
    scalar = SchemaKeyword.TAG_TYPE_INTEGER;
    return null;
  }

  @Override
  public JsonNumberFormatVisitor expectNumberFormat(JavaType type) {
    scalar = SchemaKeyword.TAG_TYPE_NUMBER;
    return null;
  }

  @Override
  public JsonBooleanFormatVisitor expectBooleanFormat(JavaType type) {
    scalar = SchemaKeyword.TAG_TYPE_BOOLEAN;
    return null;
  }
}
