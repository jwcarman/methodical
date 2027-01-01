---
description: "Describe a method's parameters and return type as JSON Schema, shaped by Jakarta Validation and OpenAPI annotations, and validate arguments against it before they bind."
---

# JSON Schema

`methodical-schema` describes a built `MethodInvoker` as JSON Schema (draft 2020-12): an
object schema of the parameters your JSON resolver binds, and a schema of the return type.
Use it wherever a caller needs to know what to send, such as a tool an LLM calls or an
RPC endpoint.

The schemas are read from the invoker itself, so they agree with how it binds: the same
parameter names, the same types (resolved against the target class), and the same rule for
which parameters are required. Schema generation is done by
[victools jsonschema-generator](https://github.com/victools/jsonschema-generator), and the
nodes it returns are Jackson 3 (`tools.jackson`) nodes.

## Add the dependency

```xml
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-schema</artifactId>
</dependency>
```

To have Jakarta Validation or OpenAPI annotations add keywords, register their library (see
[Annotations](#annotations)) and add its dependencies:

| Library | Dependencies |
|---|---|
| `JakartaValidationAnnotations` | `jakarta.validation:jakarta.validation-api` |
| `OpenApiAnnotations` | `io.swagger.core.v3:swagger-annotations`, `com.github.victools:jsonschema-module-swagger-2` |

## Describe an invoker

```java
public record Location(
    @Schema(description = "City name") @NotBlank String city,
    @Schema(description = "ISO 3166 country code") @Pattern(regexp = "[A-Z]{2}") String country) {}

public Forecast forecast(
    @Parameter(description = "Where to forecast") Location location,
    @Schema(description = "How many days ahead") @Min(1) @Max(14) int days,
    @Schema(description = "Units to report in") Optional<Units> units,
    @Size(max = 200) @Nullable String note,
    String requestId) {
  // ...
}
```

```java
// Dependency: org.jwcarman.methodical:methodical-schema
import java.util.Optional;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.methodical.schema.JakartaValidationAnnotations;
import org.jwcarman.methodical.schema.JsonSchemas;
import org.jwcarman.methodical.schema.MethodSchemas;
import org.jwcarman.methodical.schema.OpenApiAnnotations;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);

MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, weatherService, JsonNode.class)
        .resolver(new RequestIdResolver())   // supplies requestId; the caller never sends it
        .resolver(json)
        .requireValues()
        .build();

JsonSchemas types =
    JsonSchemas.builder(mapper)
        .annotations(new JakartaValidationAnnotations())
        .annotations(new OpenApiAnnotations())
        .build();
MethodSchemas schemas = MethodSchemas.create(types);
ObjectNode input = schemas.parameters(invoker, json);
Optional<ObjectNode> output = schemas.returns(invoker);
```

`input` is:

```json
{
  "type": "object",
  "properties": {
    "location": {
      "type": "object",
      "description": "Where to forecast",
      "properties": {
        "city": {
          "type": "string",
          "description": "City name",
          "minLength": 1,
          "pattern": "^[\\s\\S]*[^\\t-\\r\\x1c-\\x20\\u1680\\u2000-\\u2006\\u2008-\\u200a\\u2028\\u2029\\u205f\\u3000][\\s\\S]*$"
        },
        "country": { "type": "string", "description": "ISO 3166 country code", "pattern": "^[A-Z]{2}$" }
      },
      "required": ["city"]
    },
    "days": { "type": "integer", "description": "How many days ahead", "minimum": 1, "maximum": 14 },
    "units": {
      "description": "Units to report in",
      "anyOf": [ { "type": "string", "enum": ["METRIC", "IMPERIAL"] }, { "type": "null" } ]
    },
    "note": { "type": ["string", "null"], "maxLength": 200 }
  },
  "required": ["location", "days"]
}
```

`JsonSchemas` describes types and holds the rules for doing it: annotations, required properties
and victools' settings. `MethodSchemas` describes a method's parameters and result by those rules.
With the defaults, `MethodSchemas.create(mapper)` is enough.

Build them from the same `ObjectMapper` your resolver binds with: the members of
the types described then carry the names that mapper reads, including its naming strategy.
Both are immutable; build them once and share them.

## Describe a type

`JsonSchemas` works without a method too, for a type of your own such as a message or a
configuration file:

```java
ObjectNode accepted = types.forReading(Order.class);
ObjectNode produced = types.forWriting(new TypeRef<List<Order>>() {});
```

`forReading` describes the JSON the mapper accepts for the type, and `forWriting` the JSON it
produces. They differ when a property goes in one direction only or has another name in each. Each schema is a
standalone document.

Reading and writing are the mapper's, as in `readValue` and `writeValue`. Jackson names a
property's access from the caller's side instead: a password marked `Access.WRITE_ONLY` is one the
caller sends, so it is in `forReading` and not in `forWriting`, and `READ_ONLY` is the reverse.

Constraints written inside a `TypeRef` count too: `new TypeRef<List<@Size(max = 20) String>>() {}`
gives the items a `maxLength`. A `TypeRef` made in another way, such as `TypeRef.of(type)` or
`TypeRef.listOf(...)`, doesn't carry annotations, so any in the original are neither written nor
refused.

A property that has only a getter, such as `getTotal()` with no `total` field, is in `forWriting`
and in `MethodSchemas.returns(...)`, with the annotations on the getter, because the mapper writes
it. It isn't in `forReading`, because the mapper can't set it.

A property the mapper reads to a setter or a constructor parameter with no field of that name is in
`forReading`, and is described as a method parameter is: by the parameter's type and annotations.
Those on the property's getter count too. Where both say something, such as a description, the
parameter's is used.

A type the mapper reads with a builder (`@JsonDeserialize(builder = ...)`) has the builder's
properties in `forReading`, by the names and types the builder takes them. The annotations on the
type's own field or getter of that name count, and so do Jakarta's on the builder's parameter, field
and getters. The builder's type parameters are the type's of the same name, as Jackson has them, so a
`Builder<T>` of a `Page<T>` knows its items and a `Builder<X>` doesn't.

A property is described by the type the mapper uses, which can differ from its field's:

| Property | Described as |
|---|---|
| a `String nick` field with an `Optional<String> getNick()` | written: the getter's type, so `null` is allowed |
| a `List<String> tags` field that the constructor takes as a `String` | read: the parameter's type |
| a field with a more specific type than that, such as an `ArrayList<String>` behind a `Collection<String>` getter | the field's type |
| `@JsonFormat(pattern = ...)` | the type, without its `format`; read and written |
| `@JsonFormat(shape = ...)` | written: a string or a number, as the mapper writes it, or else any value |
| `@JsonSerialize(using = ToStringSerializer.class)` | written: a string |
| any other `@JsonSerialize`, or `@JsonRawValue` | written: any value, since what it writes isn't known |

Your own `@Schema(implementation = ...)`, or a type or definition you `configure`, comes first.

A `@JsonUnwrapped` property isn't in the schema itself. The properties of its type are, with its
prefix and suffix. They are required as in their own type, or not at all when the unwrapped property
is `@Nullable` or an `Optional`.

A constraint that doesn't fit what is written is refused, such as `@Max(9)` on a number written as a
string: see [Constraints a schema can't enforce](#constraints-a-schema-cant-enforce).

A getter that can return `null` needs a `@Nullable`, as a field does. Without one the schema says
`"type": "string"`, say, and a result with `null` there doesn't fit it.

For what a method returns, use `MethodSchemas.returns(invoker)` rather than `forWriting` with its
return type. Annotations on the method and inside its return type, as in
`List<@Size(max = 20) String> tags()`, belong to the method, so `forWriting` can't see them.

## Which parameters are described

`parameters(invoker, json)` describes only the parameters that `json`, the resolver instance
you registered, binds. A parameter another resolver supplies, such as `requestId` above, is
left out, and so is a parameter annotated with `@Argument`. To see which resolver bound each
parameter yourself, read `invoker.parameters()`: each `BoundParameter` carries the parameter's
`ParameterInfo`, the resolver that claimed it, and whether it is required or nullable.

| Parameter | In the schema |
|---|---|
| named by a `ParameterNameResolver`, `@Named` or the Java name | under the name the invoker resolves it by |
| `Optional<T>`, `OptionalInt`, `OptionalLong`, `OptionalDouble` | described as the value inside, admitting `null`, and never required |
| annotated with a known `@Nullable` | admits `null`, and not required |
| a primitive | required |
| any other type, with `requireValues()` | required |
| any other type, without `requireValues()` | not required |
| annotated with Jakarta `@NotNull`, `@NotEmpty` or `@NotBlank`, and not an `Optional<T>`, with `JakartaValidationAnnotations` registered | required, without `null` (enforced by [`methodical-jakarta-validation`](jakarta-validation.md)) |

`required` lists only what the invoker, or its validation, actually refuses. See
[Required values](parameter-resolution.md#required-values) for `requireValues()`.

## Which properties are required

Inside a parameter's type, a property is `required` when the mapper refuses an object without it,
so the schema agrees with binding whatever your mapper's settings are. With Jackson's defaults
that is a constructor or record property marked `@JsonProperty(required = true)` or
`@JsonSetter(nulls = Nulls.FAIL)`, and every one with `FAIL_ON_MISSING_CREATOR_PROPERTIES` on. A
constraint such as `@NotNull` requires a property too, with its library registered.

A record's primitive depends on Jackson's version: before 3.2 the mapper refuses `{}` for
`record Order(int count, String sku)`, and from 3.2 it reads `count` as 0. The mapper reads a
missing `sku` as `null` in both. To require them all, call `requireProperties()`:

```java
JsonSchemas types = JsonSchemas.builder(mapper).requireProperties().build();
```

| Property | By default | With `requireProperties()` |
|---|---|---|
| one the mapper refuses an object without | required | required |
| `Optional<T>`, `OptionalInt`, `OptionalLong`, `OptionalDouble` | not required | not required |
| marked with a known `@Nullable`, on the field, getter, setter or constructor parameter, and not a primitive | not required | not required |
| one the mapper doesn't read from the object: a getter alone, or `@JacksonInject` | not required | not required |
| any other | not required | required |

- **It describes; it doesn't enforce.** [`requireValues()`](parameter-resolution.md#required-values)
  makes the invoker refuse a missing parameter, but the invoker never looks inside one. To refuse a
  missing property, [validate the argument](#validating-arguments) against the schema.
- **A default of your own doesn't count.** `int count = 5` in a class with setters keeps 5 when
  `count` is missing, but the schema can't see that, so it is required. Make it
  `@Nullable Integer` to leave it out.
- **It covers every type described**, return types included: see [Return types](#return-types).

## Types the mapper reads as text or numbers

Each type is described the way the mapper writes and reads it, so an argument the mapper reads
also fits the schema:

| Type | In the schema |
|---|---|
| a type the mapper writes as text, a number or a boolean: `Currency`, `Locale`, `Charset`, `YearMonth`, `Path`, `URL`, `Year`, `AtomicInteger`, or one of your own with `@JsonValue` or a scalar serializer | `string`, `integer`, `number` or `boolean`, not an object of its fields |
| `byte`, `Byte` | `integer` from -128 to 127: the mapper reads 128 to 255 as negative |
| `long`, `Long` | `integer` below 2^63: the mapper reads `9223372036854775808.0` as one less. It refuses a number below -2^63 itself |
| `float`, `Float` | `number` within the range of a `float`: the mapper reads `1e39` as infinity |
| `byte[]` | `string` with `contentEncoding: base64` |
| `char[]` | `string` |
| `LocalTime`, `OffsetTime` | `string`, without `format: time`, which requires an offset and seconds the mapper may leave out |
| `Duration`, `Period` | `string`, without `format: duration`, which refuses negative values |
| `URI` | `string` with `format: uri-reference`, since a `URI` may be relative |
| `JsonNode` | any value |
| an enum | `enum` of the values the mapper writes for its constants (`const` for one), so `toString()`, `@JsonValue`, `@JsonProperty` and `@EnumNaming` count; `type` is `string` or `integer` when they all share it |
| `Optional<T>`, `OptionalInt`, `OptionalLong`, `OptionalDouble` inside a list or map | the value inside, or `null` |

The fields of an object are described as the mapper reads them, too:

- **Names** are the ones the mapper reads, so its naming strategy, `@JsonNaming`, `@JsonProperty`
  and mixins all count. A field whose setter and getter carry different names is described by
  the setter's.
- **A field the mapper drops on read** is left out: one outside `@JsonIncludeProperties`, one in
  `@JsonIgnoreProperties`, or one ignored by a mixin or a config override.
- **A field marked with a known `@Nullable`** admits `null`. Others don't, though the mapper
  reads `null` for any object field: the annotation is the contract, as it is for parameters.

A bound you declare, such as `@Max(10)`, replaces the type's own. A `double` has none in the schema:
only a number past 1.8E308 is read as infinity, and `SchemaValidation` refuses that itself.

Other types keep victools' description, including its `format` (`date` for `LocalDate`,
`date-time` for `Instant`, `uuid` for `UUID`). A definition provider you register with
`configure(...)` runs first, so it wins over all of these.

## Annotations

Annotations add keywords only through a library you register on the builder; none is
registered by default, and nothing is guessed from the class path. methodical provides two:

```java
JsonSchemas.builder(mapper)
    .annotations(new JakartaValidationAnnotations())
    .annotations(new OpenApiAnnotations())
    .build();
```

Each library adds the keywords of its annotations wherever they are written:

- **On a method parameter**, and on a method for its result, unless a return type mapper describes
  another type in its place.
- **On what declares a property** of the types described: its field, its getter, and the parameter
  of a constructor or setter it is read to.
- **Inside the type of any of these**, as in `List<@Size(max = 20) String> tags`: see
  [Inside a type](#inside-a-type).

| Annotation | Keywords |
|---|---|
| `@Size` | `minLength`/`maxLength`, `minItems`/`maxItems` or `minProperties`/`maxProperties`, by type |
| `@NotEmpty` | a minimum size of 1 |
| `@NotBlank` | `minLength: 1`, and a `pattern` for a character that isn't whitespace |
| `@NotNull` | `required`, and no `null` |
| `@Min`, `@Max`, `@DecimalMin`, `@DecimalMax`, `@Positive`, `@PositiveOrZero`, `@Negative`, `@NegativeOrZero` | `minimum`, `maximum`, `exclusiveMinimum`, `exclusiveMaximum` |
| `@Digits` | `exclusiveMinimum`, `exclusiveMaximum` and `multipleOf` |
| `@AssertTrue`, `@AssertFalse` | `const` |
| `@Pattern`, `@Email(regexp)` | `pattern`, [matching the whole value](#patterns); a second one goes under `allOf` |
| `@Email` | `format: email` |
| `@Schema` | `title`, `description`, `examples`, bounds, `multipleOf`, lengths, `format`, `pattern`, `enum` (allowable values), `default`, which [describes a default but doesn't supply it](parameter-resolution.md#default-values) |
| `@ArraySchema` | `minItems`, `maxItems`, `uniqueItems` |
| `@Parameter` (OpenAPI) | `description`, when `@Schema` gives none |

A constraint composed of others is written as those.

Jackson's `@JsonPropertyDescription` needs no library, and gives the `description` in the same
places. One from `@Schema` or `@Parameter` on the same element replaces it.

When several annotations set the same keyword:

- **Every limit holds**, whichever library is registered first. The tighter bound is written, and a second pattern goes under `allOf`.
- **One title, description, format, example, default or list of allowable values is written.** The
  field's is used, then its getter's, then the parameter's. For a property without a field, the
  parameter's is used first. Between two libraries, the one registered last wins.

### Constraints a schema can't enforce

JSON Schema has no equivalent of `@Past`, or of a constraint with a validator of your own. Leaving
one out would look as if it were enforced, so describing the method or type **fails** with an
`IllegalArgumentException` that names the constraint and where it is. With `SchemaValidation`, that
is a `MethodConfigurationException` when the invoker is built. It fails for a constraint:

- **without an equivalent keyword**: `@Past`, `@Future`, one with its own validator, or one composed
  with `@OverridesAttribute` or Hibernate Validator's `@ConstraintComposition`;
- **that doesn't fit the type**: `@Min` on a `String`, or `@Size` on an `Object` or a class of yours;
- **on a class**, or on a getter the mapper reads nothing by, such as `@AssertTrue boolean
  isOrdered()`. In what the mapper writes, such a getter is described like any other property;
- **inside a type where a schema has no place for it**: see [Inside a type](#inside-a-type);
- **on a field the mapper can't tell the property of**: `@Size(max = 3) private String n`, set by
  `setName` or by a builder's `withName`. Give the field the property's name, by `@JsonProperty` if
  need be, or put the constraint on the parameter;
- **on what holds the properties without a name of their own**, by `@JsonAnySetter` or
  `@JsonAnyGetter`.

If something else enforces your constraints, such as
[`methodical-jakarta-validation`](jakarta-validation.md), say so, and the schema leaves those out:

```java
JsonSchemas.builder(mapper)
    .annotations(JakartaValidationAnnotations.enforcedElsewhere())
    .build();
```

A constraint on a field left out on purpose is not looked at: one that is `@JsonIgnore`,
`@JacksonInject`, `transient` or `static`, or in `@JsonIgnoreProperties`, or whose property the mapper
only reads, or only writes. For a private field that has nothing to do with the JSON, add
`@JsonIgnore`. A constraint on a setter method itself, rather than its parameter, is not looked at
either. Validation groups are not: a constraint counts whichever group it is in.

### Patterns

Jakarta matches a regular expression against the whole value, where JSON Schema's `pattern` is
found anywhere in it. So a Jakarta one is anchored:

| `regexp` | `pattern` |
|---|---|
| `[a-z]+` | `^[a-z]+$` |
| `a\|b` | `^(?:a\|b)$` |
| `^\d{3}$` | `^\d{3}$` |
| `[a-z]+` with `CASE_INSENSITIVE` | `^(?i:[a-z]+)$` |
| `\Qa.b\E` | `^a\.b$` |

`CASE_INSENSITIVE` and `DOTALL` are the only flags with an equivalent. `MULTILINE` is left out when
the regular expression has no anchor (`^` or `$`), and `UNICODE_CASE` when it is case-sensitive, since they change
nothing then. Any other flag is [refused](#constraints-a-schema-cant-enforce), and so is a regular
expression that turns on comments itself, with `(?x)`, or `MULTILINE` before a `^` or `$`, with
`(?m)`. An OpenAPI `@Schema(pattern)` already means what JSON
Schema does, so it is written as it is.

Write an OpenAPI pattern to match the whole value too: `^[\s\S]*cat[\s\S]*$` rather than `cat`. Both
mean the same in JSON Schema, but some models that fill in arguments from a schema, such as xAI's,
take a pattern to be the whole value, and would send only `cat`.

For a schema you build yourself, `JakartaPatterns.wholeValue(regexp, flags)` does the same
conversion.

Some validators, Python's among them, let `$` match before one final newline, so they accept
`"abc\n"` for `^[a-z]+$`. `SchemaValidation` does not.

### Inside a type

Annotations inside the type of a method parameter or a field are read in the places Jakarta
Validation validates:

| Written on | Keywords go to |
|---|---|
| the elements of a `Collection`: `List<@Size(max = 20) String>` | `items` |
| the values of a `Map`: `Map<String, @Positive Integer>` | `additionalProperties` |
| the `String` keys of a `Map`: `Map<@Size(max = 8) String, Integer>` | `propertyNames` |
| what an `Optional` holds: `Optional<@Email String>` | the value itself |

These nest: `Map<String, List<@NotBlank String>>` works. Anywhere else, a constraint is
[refused](#constraints-a-schema-cant-enforce), and any other annotation is left out: after an array's element type (`String @Size(max = 3) []`; write
`@Size(max = 3) String[]` to limit the array), inside an array (`List<@NotBlank String>[]`), a
wildcard's bound (`List<? extends @NotBlank String>`), a map key that isn't a `String`, the type argument of any
other class (`Box<@NotBlank String>`), or that of a superclass (`class Names extends ArrayList<@NotBlank String>`).

`@Size` on a `byte[]` counts bytes, and the value is base64 text, so
`@Size(max = 4) byte[]` is `maxLength: 8`. A byte or two more can fit in the same length.

### Your own annotations

For annotations of your own, implement `AnnotationLibrary`. Its one method writes the keywords of an
element's annotations into the schema of its value, so a lambda will often do:

```java
import org.jwcarman.methodical.schema.JsonSchemas;

JsonSchemas.builder(mapper)
    .annotations((element, schema) -> {
      Unit unit = element.getAnnotation(Unit.class);
      if (unit != null) {
        schema.put("x-unit", unit.value());
      }
    })
    .build();
```

It is called for a parameter, a result, a field, a getter, and a type inside a type alike. When
several elements declare one property, it is called with each: the parameter first, then the getter,
then the field. Replace a keyword that says something, such as `title`, and keep the tighter of two
limits. Register a library that changes what another writes after it. Throw an
`IllegalArgumentException` to refuse an annotation a schema can't express.

The other methods are optional:

| Method | For |
|---|---|
| `requires` | whether an element's annotations require a value. Only claim it when something enforces it |
| `refusesNull` | whether they refuse `null`, even beside `@Nullable`. The same applies |
| `undescribed` | an annotation written where the schema has no place for it, to refuse it |
| `configure` | the generator's own settings, for what `describe` can't do, such as leaving a property out |

## Return types

A result is described as the mapper **writes** it, and a parameter as the mapper **reads** it, so
one type can have two different schemas:

| Property | In a parameter | In a result |
|---|---|---|
| `@JsonProperty(access = WRITE_ONLY)`, or only a setter | described | left out |
| `@JsonProperty(access = READ_ONLY)`, or only a getter, with or without a field | left out | described |
| a getter and a setter with different names | the setter's name | the getter's name |

With `requireProperties()`, a property of a result is required when the mapper always writes it.
One it leaves out for some values, as `@JsonInclude(NON_NULL)` has it do for `null`, is not, whether
that is set on the property, the class or the mapper. An `Optional` or `@Nullable` property is never
required, and admits `null`.

`returns(invoker)` describes the method's return type, resolved against the target class, so
a method inherited from `Repository<Point>` returning `T` is described as `Point`. It is
empty for `void` and `Void`.

When your methods return a wrapper the caller unwraps, such as `Result<T>`, give a return
type mapper. It receives the resolved return type and returns the type to describe, or
`void` to describe nothing:

```java
MethodSchemas schemas =
    MethodSchemas.builder(types)
        .returnType(type -> type.erasure() == Result.class
            ? type.typeArgument(Result.class, 0).orElse(TypeRef.of(void.class))
            : type)
        .build();
```

Mappers are `UnaryOperator<TypeRef<?>>`, so they chain with `andThen`. To describe any other
type, see [Describe a type](#describe-a-type).

## Tuning victools

`configure(...)` hands you victools' `SchemaGeneratorConfigBuilder` after methodical's own
settings, to add a module, an option or a definition provider. It is called twice, for the settings
that describe what the mapper reads and for those that describe what it writes. Each `configure`
adds to the ones before:

```java
import com.github.victools.jsonschema.generator.Option;
import org.jwcarman.methodical.schema.JsonSchemas;

JsonSchemas types =
    JsonSchemas.builder(mapper)
        .configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
        .build();
```

This option writes `"additionalProperties": false` on the types described, and so refuses a property
they don't list.

!!! warning "Up to 0.16.1, this leaves the arguments themselves open"
    The schema `MethodSchemas.parameters(...)` gives has no `"additionalProperties": false` of its own
    up to 0.16.1, only the objects inside it do. So `SchemaValidation` still accepts an argument that
    no parameter has, and binding ignores it. To publish a closed schema, add it yourself:
    `schemas.parameters(invoker, json).put("additionalProperties", false)`.

Methodical has no setting for the strict mode of a model provider. Such a mode may want more, such as
every property in `required`, where methodical leaves out an `Optional` or `@Nullable` one. The schema
is an `ObjectNode` of your own: change it before you send it.

Shared types are described once under `$defs` and referenced with `$ref`.

## Validating arguments

`methodical-schema-validation` adds `SchemaValidation`, an
[interceptor factory](interceptors.md#interceptor-factories) whose interceptor validates the raw
JSON argument against the method's schema before any parameter is bound, with the networknt
[json-schema-validator](https://github.com/networknt/json-schema-validator):

```xml
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-schema-validation</artifactId>
</dependency>
```

Register it first, so no interceptor binds the parameters ahead of it. A factory is registered
with `interceptorFactory(...)`:

```java
// Dependency: org.jwcarman.methodical:methodical-schema-validation
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.methodical.schema.MethodSchemas;
import org.jwcarman.methodical.schema.validation.SchemaValidation;
import tools.jackson.databind.JsonNode;

Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);
MethodSchemas schemas = MethodSchemas.create(mapper); // or from JsonSchemas with annotations

MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, target, JsonNode.class)
        .resolver(json)
        .requireValues()
        .interceptorFactory(SchemaValidation.of(schemas, json)) // before any other interceptor
        .build();
```

To check Jakarta's constraints on the bound values as well, add
`.interceptorFactory(new JakartaValidation(validator))` after it.

### An argument that carries the JSON

When the invoker's argument carries the JSON among other things, register the JSON resolver
adapted with [`from(...)`](parameter-resolution.md#an-argument-that-carries-the-json), and give
`SchemaValidation` that same resolver: it reads the JSON out of each argument the same way, and
the schema describes the parameters that resolver claims.

```java
// Dependency: org.jwcarman.methodical:methodical-schema-validation
record ToolCall(String requestId, JsonNode arguments) {}

MethodSchemas schemas = MethodSchemas.create(mapper);
var json = new Jackson3ParameterResolver(mapper).from(ToolCall::arguments);

MethodInvoker<ToolCall> invoker =
    MethodInvoker.builder(method, target, ToolCall.class)
        .resolver(json)
        .interceptorFactory(SchemaValidation.of(schemas, json))
        .build();
```

Call `from(...)` once and use that one instance for both: the schema describes the parameters the
very instance registered claims. Given another (a second `from(...)`, or the unadapted resolver),
`build()` fails rather than validating nothing.

If your resolver is your own, wrapping a JSON resolver, give `SchemaValidation` that resolver and
a function that reads the JSON: `SchemaValidation.of(schemas, yourResolver, ToolCall::arguments)`.

### Violations

An argument that breaks the schema fails with `SchemaViolationException`, before the JSON resolver
runs. `violations()` lists every violation, each a JSON Pointer to the offending value and a
message, and the exception's message lists them, one per line:

```text
Argument of WeatherService.forecast breaks its schema:
/days: must have a maximum value of 14
/location/country: does not match the regex pattern ^[A-Z]{2}$
```

So a caller hears what is wrong with its JSON, rather than how Jackson failed to bind it, and the
schema you publish is the one you enforce, `@Schema` keywords and the constraints on fields
included.

- **The JSON is read as the JSON resolvers read it.** An object is read by parameter name. An
  array is read by position, and its violations point at positions (`/1`). A `null` argument has
  no values, so it fails only on required parameters.
- **`violations()` names the offending values, `method()` the method** whose argument broke its
  schema, so a method that calls another through a validating invoker can tell that invoker's
  violations from its own.
- **Each invoker's schema is generated and compiled when it is built**, so a schema the validator
  rejects (a `pattern` the JDK cannot compile, say) fails `build()`, and a call only validates.
  One `SchemaValidation` can serve any number of builders.
- **The work is bounded.** The validator never fetches a remote `$ref`, asserts `format`, refuses
  numbers too large for a double, and stops a hostile argument after 10,000 violations.
- **A name the schema does not describe is not checked.** Inside the types described, Jackson
  can bind a property the schema does not list: an `@JsonAlias` name, or any spelling when the
  mapper accepts property names case-insensitively. Such a value reaches binding unchecked. To
  refuse names the schema does not list, [forbid additional properties](#tuning-victools). Up to
  0.16.1 that covers the objects inside the arguments, but not the arguments' own names.
- **It does not replace Bean Validation.** A schema cannot express cross-field or custom
  constraints, and leaves out those [it does not read](#inside-a-type). Keep the [Jakarta Validation interceptor](jakarta-validation.md) for those.

### Validating other JSON

`SchemaValidation` checks a method's arguments. To check any other JSON the same way, such as a
method's result against the schema `returns(...)` gives, or a reply your framework receives,
compile a `SchemaValidator`:

```java
import java.util.List;
import org.jwcarman.methodical.schema.validation.SchemaValidator;
import org.jwcarman.methodical.schema.validation.SchemaViolation;

SchemaValidator validator = SchemaValidator.compile(schema); // once
List<SchemaViolation> violations = validator.validate(json); // each time
if (!violations.isEmpty()) {
  log.warn("Invalid reply:\n{}", SchemaValidator.describe(violations));
}
```

It is the validator `SchemaValidation` uses, so it reads draft 2020-12, asserts `format`, never
loads a `$ref` from the network or the file system, and stops after a bounded amount of work.
`compile` throws `IllegalArgumentException` for a schema it cannot use. A validator is immutable
and thread-safe: compile it once and share it. `describe` gives the lines of a
`SchemaViolationException`'s message: one per violation, made safe to log, and at most
`SchemaValidator.MAX_LINES` of them.
