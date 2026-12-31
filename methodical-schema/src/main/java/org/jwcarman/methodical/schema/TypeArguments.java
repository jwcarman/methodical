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

import com.github.victools.jsonschema.generator.FieldScope;
import com.github.victools.jsonschema.generator.MemberScope;
import com.github.victools.jsonschema.generator.MethodScope;
import java.lang.reflect.AnnotatedArrayType;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Member;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import org.jwcarman.specular.TypeRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.POJONode;

/**
 * Finds the annotations on a parameter, a field or a result and inside its type, such as {@code
 * List<@Size(max = 4) String>}, and where in its schema each value is described: the elements of a
 * collection in {@code items}, the values of a map in {@code additionalProperties} and its text
 * keys in {@code propertyNames}, and what an {@code Optional} holds in the schema itself. These are
 * the places Jakarta Validation validates; one anywhere else (an array's elements, a wildcard's
 * bound, any other type's arguments) is left to {@link UndescribedAnnotations}.
 */
final class TypeArguments {

  /** Marks a node with the field it describes, until {@link #describeFields} runs. */
  private static final String FIELD = "methodical-field";

  private static final String TYPE = "type";
  private static final String REF = "$ref";
  private static final String ITEMS = "items";
  private static final String DEFS_PREFIX = "#/$defs/";

  private final ObjectNode defs;
  private final AnnotationLibraries libraries;
  private final UndescribedAnnotations undescribed;
  private final PropertyNames names;
  private final BiConsumer<AnnotatedElement, ObjectNode> keywords;
  private final Set<String> copied;

  /**
   * Creates a walk of the schemas that share {@code defs}.
   *
   * @param defs the shared definitions
   * @param libraries write an element's own keywords into the schema of the value it declares
   * @param undescribed is given the annotations that no value in the schema is described by
   * @param names the properties of the types the schemas describe
   */
  TypeArguments(
      ObjectNode defs,
      AnnotationLibraries libraries,
      UndescribedAnnotations undescribed,
      PropertyNames names) {
    this(defs, libraries, undescribed, names, libraries::describe, new HashSet<>());
  }

  private TypeArguments(
      ObjectNode defs,
      AnnotationLibraries libraries,
      UndescribedAnnotations undescribed,
      PropertyNames names,
      BiConsumer<AnnotatedElement, ObjectNode> keywords,
      Set<String> copied) {
    this.defs = defs;
    this.libraries = libraries;
    this.undescribed = undescribed;
    this.names = names;
    this.keywords = keywords;
    this.copied = copied;
  }

  /**
   * Writes the keywords of {@code element}, a parameter, a field or a method with a result, and of
   * each type inside its type.
   */
  void describe(AnnotatedElement element, ObjectNode schema) {
    describe(element, UndescribedAnnotations.typeOf(element), schema);
  }

  /**
   * Writes the keywords of the annotations inside {@code type}, when it was written out as in
   * {@code new TypeRef<List<@Size(max = 4) String>>() {}}. Only the class that makes has them.
   */
  void describe(TypeRef<?> type, ObjectNode schema) {
    Class<?> written = type.getClass();
    while (written.getSuperclass() != TypeRef.class) {
      // The arguments of a class in between: which part of the type each one becomes is not known.
      undescribed.in(written.getAnnotatedSuperclass(), List.of());
      written = written.getSuperclass();
    }
    var captured = (AnnotatedParameterizedType) written.getAnnotatedSuperclass();
    AnnotatedType argument = captured.getAnnotatedActualTypeArguments()[0];
    describe(argument, argument, schema);
  }

  /**
   * Has {@code node}, which describes {@code member}, a field or a getter without one, found by
   * {@link #describeFields}.
   *
   * @param inputs what else declares the property, such as the parameter it is read to
   * @param reformatted whether the mapper uses a format other than the type's own
   */
  static void mark(
      MemberScope<?, ?> member,
      List<AnnotatedElement> inputs,
      boolean reformatted,
      ObjectNode node) {
    if (member.isFakeContainerItemScope()) {
      return;
    }
    Member declared = member.getRawMember();
    MethodScope getter = member instanceof FieldScope field ? field.findGetter() : null;
    String kind = member instanceof FieldScope ? "field" : "getter";
    node.putPOJO(
        FIELD,
        new Marked(
            nameOf(kind, member.getDeclaredName(), declared),
            Stream.of(declared, getter == null ? null : getter.getRawMember())
                .filter(Objects::nonNull)
                .map(AnnotatedElement.class::cast)
                .toList(),
            inputs,
            true,
            reformatted,
            false));
  }

  /** As {@link #mark(MemberScope, List, boolean, ObjectNode)}, for one without a field. */
  static void mark(PropertyNames.Input input, ObjectNode node) {
    node.putPOJO(
        FIELD,
        new Marked(
            nameOf("property", input.name(), PropertyNames.memberOf(input.elements().getFirst())),
            // What it is read to first, so that where both say something, such as a description, it
            // wins.
            input.elements(),
            List.of(),
            false,
            input.reformatted(),
            input.nullable()));
  }

  private static String nameOf(String kind, String name, Member declared) {
    return "%s '%s' of %s".formatted(kind, name, declared.getDeclaringClass().getName());
  }

  /**
   * What a schema describes.
   *
   * @param name what to call it in an error
   * @param declared what declares it
   * @param others what else constrains it
   * @param generated whether the generator wrote what the annotations of a field or getter say
   * @param reformatted whether the mapper uses a format other than the type's own
   * @param nullable whether to admit null, when the schema doesn't yet
   */
  private record Marked(
      String name,
      List<AnnotatedElement> declared,
      List<AnnotatedElement> others,
      boolean generated,
      boolean reformatted,
      boolean nullable) {}

  /**
   * Writes the keywords of each field {@linkplain #mark marked} in {@code schema}, of its getter
   * and the parameter it is read to, and of each type inside their types.
   */
  void describeFields(ObjectNode schema) {
    dropFormats(schema);
    for (JsonNode node = schema.findParent(FIELD);
        node instanceof ObjectNode property;
        node = schema.findParent(FIELD)) {
      Marked marked = (Marked) ((POJONode) property.remove(FIELD)).getPojo();
      try {
        if (marked.generated()) {
          marked.declared().forEach(element -> describe(element, property));
        } else {
          write(marked.declared(), property);
        }
        // Several may bound the same value, and the last one written could be the looser.
        TypeArguments completing =
            new TypeArguments(defs, libraries, undescribed, names, libraries::complete, copied);
        marked.declared().forEach(element -> completing.describe(element, property));
        marked.others().forEach(element -> completing.describe(element, property));
      } catch (IllegalArgumentException e) {
        throw UndescribedAnnotations.cannotDescribe(marked.name(), e);
      }
      if (marked.nullable() && marked.declared().stream().noneMatch(libraries::refusesNull)) {
        ObjectNode value = property.deepCopy();
        property.removeAll();
        property.setAll(SchemaNodes.orNull(value));
      }
    }
  }

  /** Writes the keywords of each of {@code elements}, but for those an earlier one has written. */
  private void write(List<AnnotatedElement> elements, ObjectNode schema) {
    TypeArguments writing =
        new TypeArguments(defs, libraries, undescribed, names, libraries::write, copied);
    ObjectNode before = schema.deepCopy();
    for (AnnotatedElement element : elements) {
      ObjectNode after = before.deepCopy();
      writing.describe(element, after);
      SchemaNodes.addChanges(schema, before, after);
    }
  }

  /** A property's keywords can be in one part of an {@code allOf}, and its type's in another. */
  private static void dropFormats(JsonNode schema) {
    if (reformatted(schema)
        || schema.path("allOf").valueStream().anyMatch(TypeArguments::reformatted)) {
      SchemaNodes.dropFormats(schema);
    }
    schema.forEach(TypeArguments::dropFormats);
  }

  private static boolean reformatted(JsonNode schema) {
    return schema.path(FIELD) instanceof POJONode node && ((Marked) node.getPojo()).reformatted();
  }

  /** Removes each shared definition that every use in {@code schema} now has a copy of. */
  void removeUnshared(ObjectNode schema) {
    copied.removeAll(schema.findValuesAsString(REF));
    copied.removeAll(defs.findValuesAsString(REF));
    copied.forEach(reference -> defs.remove(reference.replace(DEFS_PREFIX, "")));
  }

  private void describe(AnnotatedElement element, AnnotatedType type, ObjectNode schema) {
    ObjectNode value = SchemaNodes.besidesNull(schema);
    String reference = value.path(REF).asString("");
    JsonNode shared = defs.path(reference.replace(DEFS_PREFIX, ""));
    if (shared instanceof ObjectNode definition && Map.class.isAssignableFrom(rawType(type))) {
      // Keywords for this use alone can't go in the shared definition, so it gets a copy.
      ObjectNode shape = definition.deepCopy();
      shape.setAll(value);
      shape.remove(REF);
      ObjectNode own = shape.deepCopy();
      describe(element, type, own);
      if (!own.equals(shape)) {
        copied.add(reference);
        value.remove(REF);
        value.setAll(own);
      }
    } else {
      describeValue(element, type, value);
    }
    if (libraries.refusesNull(element)) {
      SchemaNodes.refuseNull(schema);
    }
  }

  private void describeValue(AnnotatedElement element, AnnotatedType type, ObjectNode schema) {
    keywords.accept(element, schema);
    if (type instanceof AnnotatedArrayType array
        && rawType(array.getAnnotatedGenericComponentType()) == Optional.class) {
      admitNull(schema);
    }
    Set<AnnotatedType> described = new HashSet<>();
    if (type instanceof AnnotatedParameterizedType parameterized
        && !names.onlyReadAsObject(rawType(type))) {
      describe(argument(parameterized, Optional.class, 0), schema, described);
      Optional<AnnotatedType> item = argument(parameterized, Collection.class, 0);
      if (item.filter(of -> rawType(of) == Optional.class).isPresent()) {
        admitNull(schema);
      }
      describe(item, schema.get(ITEMS), described);
      describeKeys(argument(parameterized, Map.class, 0), schema, described);
      describe(
          argument(parameterized, Map.class, 1), schema.get("additionalProperties"), described);
    }
    undescribed.besides(described, element, type);
  }

  /** An empty {@code Optional} item is null, which the generator leaves out for a field. */
  private static void admitNull(ObjectNode list) {
    if (list.get(ITEMS) instanceof ObjectNode items && SchemaNodes.besidesNull(items) == items) {
      list.set(ITEMS, SchemaNodes.orNull(items));
    }
  }

  private void describe(
      Optional<AnnotatedType> argument, JsonNode schema, Set<AnnotatedType> described) {
    if (schema instanceof ObjectNode value) {
      argument.ifPresent(type -> {
        describe(type, type, value);
        described.add(type);
      });
    }
  }

  /** A property name is always text, so only text keys can be described, of what is an object. */
  private void describeKeys(
      Optional<AnnotatedType> argument, ObjectNode schema, Set<AnnotatedType> described) {
    argument
        .filter(key -> key.getType() == String.class && "object".equals(SchemaNodes.typeOf(schema)))
        .ifPresent(key -> {
          // A field, its getter and its input can each constrain the keys: all of them hold.
          ObjectNode names = schema.objectNode().put(TYPE, "string");
          if (schema.get("propertyNames") instanceof ObjectNode existing) {
            names.setAll(existing);
          }
          keywords.accept(key, names);
          described.add(key);
          names.remove(TYPE);
          if (!names.isEmpty()) {
            schema.set("propertyNames", names);
          }
        });
  }

  /**
   * The argument of {@code type} that is {@code container}'s at {@code index}, by what it means and
   * not its position: {@code class ByValue<V, K> extends HashMap<K, V>} has its keys second. Empty
   * when {@code type} is not a {@code container}, or fixes that argument itself.
   */
  private static Optional<AnnotatedType> argument(
      AnnotatedParameterizedType type, Class<?> container, int index) {
    Class<?> raw = rawType(type);
    TypeVariable<?>[] variables = raw.getTypeParameters();
    TypeRef<?>[] own = Arrays.stream(variables).map(TypeRef::of).toArray(TypeRef<?>[]::new);
    return TypeRef.parameterized(raw, own)
        .typeArgument(container, index)
        .map(argument -> Arrays.asList(variables).indexOf(argument.type()))
        .filter(position -> position >= 0)
        .map(position -> type.getAnnotatedActualTypeArguments()[position]);
  }

  static Class<?> rawType(AnnotatedType annotated) {
    Type type = annotated.getType();
    Type raw = type instanceof ParameterizedType parameterized ? parameterized.getRawType() : type;
    return raw instanceof Class<?> declared ? declared : Object.class;
  }
}
