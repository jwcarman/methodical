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
| `JakartaValidationAnnotations` | `jakarta.validation:jakarta.validation-api`, `com.github.victools:jsonschema-module-jakarta-validation` |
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
Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);

MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, weatherService, JsonNode.class)
        .resolver(new RequestIdResolver())   // supplies requestId; the caller never sends it
        .resolver(json)
        .requireValues()
        .build();

MethodSchemas schemas =
    MethodSchemas.builder(mapper)
        .annotations(new JakartaValidationAnnotations())
        .annotations(new OpenApiAnnotations())
        .build();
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
        "city": { "type": "string", "description": "City name", "minLength": 1 },
        "country": { "type": "string", "description": "ISO 3166 country code", "pattern": "[A-Z]{2}" }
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

Build `MethodSchemas` from the same `ObjectMapper` your resolver binds with: the members of
the types described then carry the names that mapper reads, including its naming strategy.
`MethodSchemas` is immutable; build it once and share it.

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
| annotated with Jakarta `@NotNull`, `@NotEmpty` or `@NotBlank`, with `JakartaValidationAnnotations` registered | required (enforced by [`methodical-jakarta-validation`](jakarta-validation.md)) |

`required` lists only what the invoker, or its validation, actually refuses. See
[Required values](parameter-resolution.md#required-values) for `requireValues()`.

## Types the mapper reads as text or numbers

Each type is described the way the mapper writes and reads it, so an argument the mapper reads
also fits the schema:

| Type | In the schema |
|---|---|
| a type the mapper writes as text, a number or a boolean: `Currency`, `Locale`, `Charset`, `YearMonth`, `Path`, `URL`, `Year`, `AtomicInteger`, or one of your own with `@JsonValue` or a scalar serializer | `string`, `integer`, `number` or `boolean`, not an object of its fields |
| `byte`, `Byte` | `integer` from -128 to 127: the mapper reads 128 to 255 as negative |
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

Other types keep victools' description, including its `format` (`date` for `LocalDate`,
`date-time` for `Instant`, `uuid` for `UUID`). A definition provider you register with
`configure(...)` runs first, so it wins over all of these.

## Annotations

Annotations add keywords only through a library you register on the builder; none is
registered by default, and nothing is guessed from the class path. methodical provides two:

```java
MethodSchemas.builder(mapper)
    .annotations(new JakartaValidationAnnotations())
    .annotations(new OpenApiAnnotations())
    .build();
```

Each library adds keywords in two places:

- **On the fields of the types described**, victools' own Jakarta and Swagger modules write
  them.
- **On method parameters**, which victools never sees because it describes types, methodical
  writes the same keywords.

| Annotation | Keywords |
|---|---|
| `@Size` | `minLength`/`maxLength`, `minItems`/`maxItems` or `minProperties`/`maxProperties`, by type |
| `@NotEmpty`, `@NotBlank` (on text) | a minimum size of 1 |
| `@Min`, `@Max`, `@DecimalMin`, `@DecimalMax`, `@Positive`, `@PositiveOrZero`, `@Negative`, `@NegativeOrZero` | `minimum`, `maximum`, `exclusiveMinimum`, `exclusiveMaximum` |
| `@Pattern`, `@Email(regexp)` | `pattern` |
| `@Email` | `format: email` |
| `@Schema` | `title`, `description`, `examples`, bounds, `multipleOf`, lengths, `format`, `pattern`, `enum` (allowable values), `default` |
| `@ArraySchema` | `minItems`, `maxItems`, `uniqueItems` |
| `@Parameter` (OpenAPI) | `description`, when `@Schema` gives none |

When a Jakarta constraint and `@Schema` set the same keyword, the Jakarta value wins, as it
does in victools.

For annotations of your own, implement `AnnotationLibrary`: `register` adds what you need for
the fields of the types described (usually a victools module), `apply` writes keywords for a
method parameter, and `requires` says whether a parameter's annotations require a value. Claim
`requires` only for annotations something enforces.

## Return types

`returns(invoker)` describes the method's return type, resolved against the target class, so
a method inherited from `Repository<Point>` returning `T` is described as `Point`. It is
empty for `void` and `Void`.

When your methods return a wrapper the caller unwraps, such as `Result<T>`, give a return
type mapper. It receives the resolved return type and returns the type to describe, or
`void` to describe nothing:

```java
MethodSchemas schemas =
    MethodSchemas.builder(mapper)
        .returnType(type -> type.erasure() == Result.class
            ? type.typeArgument(Result.class, 0).orElse(TypeRef.of(void.class))
            : type)
        .build();
```

Mappers are `UnaryOperator<TypeRef<?>>`, so they chain with `andThen`. To describe any other
type, call `schemaOf(TypeRef)`.

## Tuning victools

`configure(...)` hands you victools' `SchemaGeneratorConfigBuilder` after methodical's own
settings, to add a module, an option or a definition provider:

```java
MethodSchemas schemas =
    MethodSchemas.builder(mapper)
        .configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))
        .build();
```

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
Jackson3ParameterResolver json = new Jackson3ParameterResolver(mapper);

MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, target, JsonNode.class)
        .resolver(requestIds)
        .resolver(json)
        .requireValues()
        .interceptorFactory(SchemaValidation.of(schemas, json)) // first
        .interceptorFactory(new JakartaValidation(validator))
        .build();
```

### An argument that carries the JSON

When the invoker's argument carries the JSON among other things, register the JSON resolver
adapted with [`from(...)`](parameter-resolution.md#an-argument-that-carries-the-json), and give
`SchemaValidation` that same resolver: it reads the JSON out of each argument the same way, and
the schema describes the parameters that resolver claims.

```java
record ToolCall(String requestId, JsonNode arguments) {}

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
/location/country: does not match the regex pattern [A-Z]{2}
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
  refuse names the schema does not list, forbid additional properties:
  `configure(config -> config.with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT))`.
- **It does not replace Bean Validation.** A JSON Schema `pattern` matches anywhere in the value,
  where Jakarta's `@Pattern` must match all of it, and a schema cannot express cross-field or custom
  constraints. Keep the [Jakarta Validation interceptor](jakarta-validation.md) for those.

### Validating other JSON

`SchemaValidation` checks a method's arguments. To check any other JSON the same way, such as a
method's result against the schema `returns(...)` gives, or a reply your framework receives,
compile a `SchemaValidator`:

```java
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
