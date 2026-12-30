# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Breaking changes

- **`JakartaValidationInterceptor` is now `JakartaValidation`, a `MethodInterceptorFactory`.** It works out each invoker's validation groups once, when the invoker is built, rather than looking them up on every call. Replace `.interceptor(new JakartaValidationInterceptor(validator))` with `.interceptorFactory(new JakartaValidation(validator))`, and a `JakartaValidationInterceptor` bean with a `JakartaValidation` bean.
- **A missing value for a primitive parameter now fails with `ParameterResolutionException`.** When a resolver produces `null` for a primitive parameter (for example a JSON resolver given `{}` for `int qty`), the call fails before reaching the method, with a message naming the parameter: `No value for argument 'qty'`. Previously `Method.invoke` threw an `IllegalArgumentException` wrapping a `NullPointerException` that named neither the parameter nor the cause. Code that caught `IllegalArgumentException` for this case should catch `ParameterResolutionException`.
- **Build-time failures throw the new `MethodConfigurationException`, not `ParameterResolutionException`.** `build()` throws it when no resolver binds a parameter or an `@Argument` parameter can't take the argument, with `method()` and `parameter()` naming what is wrong. `SchemaValidation` throws it, instead of `IllegalStateException`, when it can't compile a method's schema or `boundBy` is the wrong instance. Catch `MethodConfigurationException` around `build()`.
- **`ParameterResolutionException` is about invoke-time values only, and its constructors take a `Reason` and no message.** Replace `new ParameterResolutionException(message, cause)` in a custom resolver with `new ParameterResolutionException(Reason.INVALID, cause)`, or `(Reason.INVALID, expected, cause)`, and put your detail in the cause. Methodical writes the message.
- **Binding failures have new messages**, safe to send to the caller: `No value for argument 'n'`, `Argument 'n' requires a value`, `Invalid value for argument 'n': expected integer`. They never quote the value sent; the JSON resolvers' `Unable to deserialize parameter "n": ...` text is now only in the cause.
- **A `MethodicalException` thrown from a method's body is wrapped in `MethodInvocationException`.** A `ParameterResolutionException` from another invoker the method called, for example, used to pass through and look like this invoker's own binding failure. Other runtime exceptions still pass through unchanged.
- **Schemas are stricter in three ways**, for invokers that use `SchemaValidation` or publish the schemas. Jakarta's `@Pattern` and `@Email(regexp)` match the whole value (`[a-z]+` is written `^[a-z]+$`), as Jakarta does; a flag that has an effect, other than `CASE_INSENSITIVE` and `DOTALL`, fails when the schema is generated. A `long` has an upper bound and a `float` both, because the mapper silently changes some numbers past them. A property of a described type is `required` when the mapper refuses an object without it.
- **Describing a method or type fails for a Jakarta constraint the schema can't enforce**, with `JakartaValidationAnnotations` registered: `@Past`, a constraint with a validator of its own, `@Min` on a `String`, a constraint on a class, or one inside `Box<@Size(max = 3) String>` or a wildcard. They were left out without a word. The `IllegalArgumentException` (`MethodConfigurationException` from `SchemaValidation`) says which and where. If something else enforces them, such as `methodical-jakarta-validation`, register `JakartaValidationAnnotations.enforcedElsewhere()` instead.
- **A method's result is described as the mapper writes it**, not as it reads it. `MethodSchemas.returns(...)` leaves out a write-only property such as a password, includes a read-only one or one that has only a getter, and uses the name a getter is written by. Mark a getter that can return `null` as `@Nullable`, as you would a field: its result fits the schema only then. With `requireProperties()` it requires only what the mapper always writes, so a property under `@JsonInclude(NON_NULL)` is no longer required. To describe results, `configure(...)` settings and `AnnotationLibrary.register` now run twice.

### Added

- **More Jakarta constraints reach the schema**: `@Digits`, `@AssertTrue`, `@AssertFalse`, a `pattern` for `@NotBlank` that refuses blank text, repeated constraints such as two `@Pattern`s, constraints composed of others on a parameter or inside a type, and those on a method's result. `@NotNull` on a value of any type refuses `null`.
- **`AnnotationLibrary.complete` and `AnnotationLibrary.undescribed`** let a library of your own refuse an annotation the schema doesn't enforce.
- **`Nullables.isMarkedNullable(Method)`** says whether what a method returns is marked `@Nullable`.
- **Constraints inside the type of a parameter or a field reach its schema**: `List<@Size(max = 20) String> tags` gives `items` a `maxLength`. Read on the elements of a collection, the values and `String` keys of a map, and what an `Optional` holds, at any depth. `AnnotationLibrary.apply` takes an `AnnotatedElement`: the parameter, or a type inside its type or a field's. `AnnotationLibrary.refusesNull` says whether an annotation refuses `null`.
- **`JsonSchemas.Builder.requireProperties()`** lists every property of the described types as `required`, unless it is an `Optional` or marked `@Nullable`. It describes only: use `SchemaValidation` to refuse an argument without them.
- **`JakartaPatterns.wholeValue(regexp, flags)`** converts a Jakarta regular expression to a JSON Schema `pattern` as `JakartaValidationAnnotations` does, for schemas you build yourself.
- **`ParameterNameResolver`**, registered with `MethodInvoker.Builder.nameResolver(...)`, supplies the name each parameter is resolved by (`ParameterInfo.name()`). Use it to honor your own naming annotation without writing your own JSON resolver. Name resolvers are tried in registration order; when none returns a name, `@Named` is used, then the Java parameter name.
- **`ParameterInfo.defaultName(Parameter)`** returns that default name: the `@Named` value, or else the Java parameter name.
- **`JsonSchemas`** in `methodical-schema` describes any Java type, without a method: `forReading(type)` as the mapper accepts it and `forWriting(type)` as it produces it, for a `Class` or a `TypeRef`. Its builder holds the rules, `annotations(...)`, `requireProperties()` and `configure(...)`; `MethodSchemas.create(jsonSchemas)` describes methods by the same ones. Constraints inside a type written out, as in `new TypeRef<List<@Size(max = 20) String>>() {}`, are written too. If you used a snapshot, those settings were on `MethodSchemas.builder(mapper)`, which is now `MethodSchemas.builder(jsonSchemas)`, and `schemaOf(TypeRef)` is `JsonSchemas.forReading(TypeRef)`.
- **`methodical-schema`**, a new module: `MethodSchemas` generates JSON Schemas (draft 2020-12, with victools) of a built invoker's parameters and return type. `parameters(invoker, resolver)` describes the parameters that resolver binds, by the names the invoker resolves them by, with their types resolved against the target and `required` matching what the invoker enforces. `returns(invoker)` describes the return type, through an optional `UnaryOperator<TypeRef<?>>` mapper that unwraps your own result wrappers. Register `JakartaValidationAnnotations` or `OpenApiAnnotations` (or your own `AnnotationLibrary`) on the `JsonSchemas` builder, and their annotations add keywords on parameters as well as on the fields of the types described.
- **`MethodInvoker.Builder.requireValues()`** makes a value required for every reference-type parameter not marked nullable: a missing one fails with `ParameterResolutionException` naming the parameter. A parameter opts out with `Optional` or a known `@Nullable` (JSpecify's, Jakarta's, JSR-305's, Spring's, JetBrains', the Checker Framework's, AndroidX's or SpotBugs').
- **`MethodInvoker.parameters()`, `method()` and `targetType()`** report what a built invoker binds: each `BoundParameter` carries the parameter's `ParameterInfo`, the resolver that claimed it, and whether it is required or nullable. They are default methods that throw `UnsupportedOperationException`, so existing `MethodInvoker` implementations and lambdas still compile.

- **`MethodInterceptorFactory`**, registered with `MethodInvoker.Builder.interceptorFactory(...)`, makes the interceptor for one invoker when it is built: `create(BoundMethod)` receives the method, the target type and the bound parameters, so an interceptor can prepare what it needs once rather than on every call. Factories and interceptors share one order; `interceptor(...)` is unchanged.
- **`methodical-schema-validation`**, a new module: `SchemaValidation`, an interceptor factory, validates a JSON argument against the method's schema (from `methodical-schema`) before any parameter is bound, with the networknt json-schema-validator, and throws `SchemaViolationException` listing each violation as a JSON Pointer and a message, with `method()` naming the method. The schema is compiled when the invoker is built. Register it first. `SchemaValidation.of(schemas, json)` validates invokers whose argument is the JSON; give it a JSON resolver adapted with `from(...)` for invokers whose argument carries the JSON, such as a framework's request.
- **`ParameterResolver.from(...)`** adapts any resolver to invokers whose argument carries that resolver's argument: `new Jackson3ParameterResolver(mapper).from(ToolCall::arguments)` binds from the JSON a `ToolCall` holds. It returns a `ParameterResolver.Adapted`, which keeps the resolver and the function.
- **`MethodSchemas.mapper()`** returns the mapper the schemas were built with, so a framework can check that its JSON resolver binds with the same one.
- **`MethodSchemas.parameters(List<BoundParameter>, resolver)`** describes bound parameters, as a `BoundMethod` reports them.
- **`SchemaValidator`** in `methodical-schema-validation` validates any JSON against a schema, as `SchemaValidation` validates arguments: `SchemaValidator.compile(schema).validate(json)` returns the violations, and `SchemaValidator.describe(violations)` gives them as text, one safe-to-log line each.
- **`ParameterResolutionException` says why and where a binding failed.** `reason()` is `MISSING` (no value), `NULL` (a value was sent and binds to `null`) or `INVALID` (a value the resolver can't read); `expected()` says what the resolver expected; `method()`, `parameter()` and `resolver()`, the registered instance, say where. A framework can check `resolver()` to tell a caller's bad input from its own context parameter having no value.
- **`ParameterResolver.Binding.NULL`** lets a binding say a value was sent and binds to `null`. The method receives `null` or the empty `Optional`; a required parameter fails with `NULL` instead of `MISSING`. The JSON resolvers return it for JSON `null`, and for a value that reads as `null`, such as `""` for a `LocalDateTime`.
- **The Jackson resolvers fill in `expected()`** with the JSON type the mapper writes the parameter's type as, such as `integer`, when the value sent has a different JSON type.
- **`Nullables`** in core tells whether an annotation, a parameter or a field is marked with one of the `@Nullable` annotations `requireValues()` honors, so custom resolvers and schema generators can treat nullability the same way.

### Changed

- `JakartaValidationAnnotations` no longer needs `com.github.victools:jsonschema-module-jakarta-validation`: remove it from your build.
- `methodical-bom` is flattened: importing it manages Methodical's modules only. Before, it also
  brought in its parent's managed versions, which were all of Spring Boot's.
- Methodical builds on `org.jwcarman:oss-parent` instead of `spring-boot-starter-parent`. The
  published jars and their dependencies are unchanged.
- **Parameters are bound lazily when an invoker has interceptors**: the resolvers run the first time an interceptor calls `resolvedParameters()`, or when the chain reaches the method, not before the first interceptor. An interceptor that only reads `argument()` now runs before binding, and a binding failure (`ParameterResolutionException`, say) is thrown inside the chain, where the interceptors around it see it, rather than from `invoke` before any of them runs. Invokers without interceptors are unchanged.

### Fixed

- **A property the mapper reads to a setter or a constructor parameter is described when no field has its name.** It was left out, so a caller wasn't told of it. What the annotations on that parameter and on the property's getter say is in the schema; a constraint there was refused.
- **A `@JsonUnwrapped` property is described by the properties that take its place**, with its prefix and suffix. The schema required the property itself, which the mapper never writes, so it refused every valid value.
- **A property is described by the type and format the mapper uses for it.** The type is the getter's when written and the setter's or constructor parameter's when read, where that differs from the field's: an `Optional<String> getNick()` over a `String` field admits `null`. A `@JsonFormat(pattern)` drops the type's `format`. In what is written, `@JsonFormat(shape)` and `@JsonSerialize` count too, and a property whose serializer doesn't tell what it writes is described as any value. A constraint that doesn't fit the value written, such as `@Max` on a number written as a string, is refused.
- **A `List<Optional<...>>` or `Optional<...>[]` is described with its items.** For an enum or a record inside, on a parameter or nested, the items admitted anything; on a field, they refused the `null` the mapper reads.
- **`@NotNull` on an `Optional` no longer makes it required**, since an empty one satisfies it. `@NotNull` beside `@Nullable` no longer admits `null`.
- **`JsonSchemas.Builder.configure(...)` settings are not run on the private fields of a type described as text or a number**, such as `YearMonth`.
- **`@Size` on a `byte[]` or `char[]` limits the length of its text**, in base64 for a `byte[]`. On a parameter it refused allowed values, and on a field it checked nothing.
- **A constraint on a `Map` parameter is no longer lost when another parameter has the same type.** The shared type moved to `$defs`, where a constraint for one use could not go. That use now has its own copy.
- **`@Schema(minimum, maximum)` on a `byte` parameter** replaces the bounds of `byte`, where it was ignored.
- **A `@Nullable` on a constructor parameter, a getter or a setter's parameter** makes its property admit `null`, as one on the field does, mixins included. One on a primitive changes nothing: the mapper refuses `null` for it.
- **Schemas describe types the mapper reads as text or numbers as text or numbers.** `Currency`, `Locale`, `Charset`, `YearMonth`, `MonthDay`, `ZoneOffset`, `InetAddress`, `Pattern`, `File`, `Path`, `TimeZone`, `URL`, `StringBuilder`, `Year`, `AtomicInteger`, and your own types with `@JsonValue` or a scalar serializer, were described as objects of their fields, so `SchemaValidation` refused the text the mapper reads and passed objects the mapper could not read. `MethodSchemas` now asks the mapper what each type is written as. `byte` and `Byte` are integers from -128 to 127 (they were described as strings), `byte[]` is base64 text and `char[]` is text, `JsonNode` is any value, and `LocalTime`, `OffsetTime`, `Duration`, `Period` and `URI` no longer carry a `format` the mapper's own text fails (`URI` is `uri-reference`).
- **Schemas describe objects and enums as the mapper reads them.** An enum's values are the ones the mapper writes, so a `toString()` override, `@EnumNaming`, or an `int` `@JsonValue` (described as `integer`, not `string`) no longer yields values the mapper refuses. An `Optional` inside a list or map admits `null`. A field is named as the mapper reads it, even when its getter is named otherwise, and a field the mapper drops on read (`@JsonIncludeProperties`, `@JsonIgnoreProperties`, a mixin, a config override) is left out. A field marked `@Nullable` admits `null`.
- **`Optional` parameters receive an empty value, not `null`, when their value is missing.** This applies to `Optional`, `OptionalInt`, `OptionalLong` and `OptionalDouble`, and to every resolver, including your own.

## [0.14.0] - 2026-12-17

### Fixed

- **`@Argument` parameters receive the raw argument even when a JSON resolver is registered.** The built-in `@Argument` resolver used to run after the resolvers registered on the builder. `Jackson3ParameterResolver`, `Jackson2ParameterResolver` and `GsonParameterResolver` bind every parameter, so with one of them registered an `@Argument` parameter was looked up by name in the JSON and usually received `null`. `MethodInvoker.Builder.build()` now consults the `@Argument` resolver first, so an annotated parameter always gets the argument passed to `invoke`. A custom resolver can no longer supply an `@Argument` parameter. The "Tried" list in the no-resolver error now starts with `ArgumentParameterResolver`.

### Documentation

- **Methodical has a documentation site** at [jwcarman.org/methodical](https://jwcarman.org/methodical/), with guides to getting started, parameter resolution, interceptors, Jakarta Bean Validation, custom resolvers, exception handling and native images. The README is now a short overview that links to it.

## [0.13.0] - 2026-12-17

### Breaking changes

- **`@Argument` binding follows javac for type variables nested in a type argument.** Specular 0.6.0 makes assignability exact, so an `@Argument` parameter typed with a method's own unresolved type variable inside a type argument now rejects a concrete argument type: `<T> void m(@Argument List<T> items)` no longer binds a `List<String>` argument, and `<N extends Number> ... List<N>` no longer binds `List<Integer>`. `MethodInvoker.Builder.build()` throws `ParameterResolutionException` for such a method. Declare the parameter with the concrete type (`List<String>`), or resolve the variable at class level (`class StringHandler extends Handler<String>`). A bare method-level `T` was already rejected under every earlier Specular version, and class-level variables resolved through the target class still bind.

### Fixed

- **`@ValidationGroups` no longer leaks between same-arity overloads.** When `JakartaValidationInterceptor` found no `@ValidationGroups` on a method and looked at its supertypes, it matched supertype methods by name and parameter count only. So with `op(Integer)` annotated and `op(String)` not, `op(String)` was validated with `op(Integer)`'s groups. A supertype method now counts only if the method actually overrides it: same name, and the same parameter types once the supertype's type variables are resolved against the implementing class. Generic overrides such as `Handler<T>.handle(T)` → `StringHandler.handle(String)` still match.

### Changed

- **Specular upgraded from 0.5.0 to 0.6.0.** Specular no longer depends on Commons Lang and has no runtime dependencies. See the [Specular 0.6.0 release notes](https://github.com/jwcarman/specular/releases/tag/0.6.0).
- **`methodical-jakarta-validation` no longer uses Commons Lang.** It called `ClassUtils.getAllSuperclasses`/`getAllInterfaces` but never declared `commons-lang3`, relying on Specular to bring it in. A small JDK-only `ClassHierarchy` helper replaces both and returns the same classes in the same order, so annotation lookup order is unchanged. Methodical no longer depends on Commons Lang at all.
- **Built and tested against Spring Boot 4.2.0's dependency set** (Jackson 2.21.8 / 3.1.8, Gson 2.14.0, Hibernate Validator 9.1.6). Jackson and Gson stay `provided`, so applications keep the versions they choose.

## [0.12.0] - 2026-12-17

### Changed

- **Specular upgraded from 0.4.0 to 0.5.0.** `ParameterInfo.resolvedType()` now delegates to Specular's new `TypeRef.erasure()` instead of methodical's own private copy of the JLS erasure. Behavior is unchanged: it never returns `null` and never throws. Specular 0.5.0 also rejects out-of-bounds type arguments in `parameterized()`/`where()` and tightens `supertype()`; methodical calls neither, but code that uses `TypeRef` directly may be affected. See the [Specular 0.5.0 release notes](https://github.com/jwcarman/specular/releases/tag/0.5.0).

## [0.11.0] - 2026-12-16

### Breaking changes

- **Specular upgraded from 0.3.0 to 0.4.0.** Specular's `TypeRef` is part of methodical's public API (`ParameterInfo.type()`, `ParameterInfo.accepts(TypeRef)`, `MethodInvoker.builder(Method, Object, TypeRef)`), so its breaking changes reach callers that use `TypeRef` directly: `getType()` is now `type()`, and `getRawType()` is replaced by `rawClass()`, which throws for a type with no single erased class. See the [Specular 0.4.0 changelog](https://github.com/jwcarman/specular/releases/tag/0.4.0) for the full list.
- **`MethodInvoker.Builder.build()` rejects a method that the target does not declare or inherit.** Specular 0.4.0 throws `IllegalArgumentException` when the target's class is not a subtype of the method's declaring class. Before, this went undetected until invocation.

### Fixed

- **`ParameterInfo.resolvedType()` no longer returns `null`.** For a parameter typed by a type variable that cannot be resolved against the target class, such as a method-level `<T> void m(T t)`, it returned `null`. It now returns the JLS erasure: the variable's first bound, so `<T>` gives `Object` and `<N extends Number>` gives `Number`. Generic arrays erase to an array of the component's erasure (`List<String>[]` gives `List[]`).
- **Generic array parameters resolve against the target class.** Specular 0.4.0 substitutes type variables inside arrays, so a `List<T>[]` parameter declared on a generic base class now resolves `T` through the subclass.

## [0.10.1] - 2026-12-16

### Fixed

- **JSON parameter resolvers now deserialize into the full generic parameter type.** `Jackson3ParameterResolver`, `Jackson2ParameterResolver` and `GsonParameterResolver` used the erased raw class (`ParameterInfo.resolvedType()`), so a parameter declared `List<Item>` was bound as a list of maps (`LinkedHashMap` / `LinkedTreeMap`) and callers hit a `ClassCastException` on element access. They now use `ParameterInfo.genericType()`, including type variables resolved against the target class.

## [0.10.0] - 2026-07-30

### Changed

- **`JakartaValidationInterceptor` memoizes validation-group resolution.** The `@ValidationGroups` lookup (a hierarchy walk over the target's superclasses and interfaces, each visited via `getDeclaredMethods()`, which allocates a fresh `Method[]`) is a pure function of the `(method, target class)` pair and now runs once per distinct pair instead of on every invocation. Under load this removes the reflection and its `Method[]`/`Class[]` allocation from the hot path entirely; behavior is unchanged. The cache is scoped to the interceptor instance (bounded by the application's handler-method set, no eviction needed).

## [0.9.2] - 2026-04-21

### Changed

- **`JakartaValidationInterceptor.toString()`** now returns a full action-oriented description (`"Validates method parameters and return value against Jakarta Bean Validation constraints"`) to match the style of descriptor entries produced by other interceptors in an observability chain.

## [0.9.1] - 2026-04-21

### Fixed

- **`MethodInvoker` is a `@FunctionalInterface` again.** 0.9.0 dropped the annotation to make room for an abstract `describe()` method, which broke lambda-based implementations. `describe()` is now a `default` method (returning the invoker's runtime class name, `"invoke"`, and an empty interceptor list), so lambdas satisfy the interface once more. Implementations that already override `describe()` — notably the builder-produced `DefaultMethodInvoker` — are unaffected.

## [0.9.0] - 2026-04-21

### Breaking changes

- **`MethodInvoker` is no longer a `@FunctionalInterface`.** A new abstract method `describe()` returning a `MethodInvoker.Descriptor` has been added, so lambda expressions no longer satisfy the interface. Obtain invokers via `MethodInvoker.builder(...)` — which has always been the documented entry point — and the descriptor is populated automatically.

### Added

- **`MethodInvoker.describe()`** returns an inert, human-readable snapshot of what the invoker wraps, intended for observability surfaces (actuator endpoints, logs, diagnostics). The snapshot is precomputed at construction and contains:
  - `declaringClassName` — fully-qualified name of the class declaring the method (matches `Method#getDeclaringClass`).
  - `methodName` — the method's simple name.
  - `interceptors` — `toString()` of each interceptor in registration order (outermost first).
- **`JakartaValidationInterceptor.toString()`** now returns `"Jakarta Bean Validation"` so descriptors read naturally instead of `ClassName@hashcode`.

## [0.8.0] - 2026-04-19

### Breaking changes

- **`MethodInvokerFactory` interface and `DefaultMethodInvokerFactory` class removed.** Replaced by a nested public interface `MethodInvoker.Builder<A>` with `.resolver(...)` / `.interceptor(...)` / `.build()`. The concrete implementation (`DefaultMethodInvokerBuilder`) is package-private; users obtain builders via `MethodInvoker.builder(method, target, argumentType)`. The old factory interface + implementation provided no value over a direct builder for a stateless, single-implementation construction operation.
- **`MethodInvokerConfig<A>` interface removed.** The separate "config surface without `build()`" interface is absorbed into `MethodInvoker.Builder<A>`. Helpers that want to accept configuration contributions take `Consumer<MethodInvoker.Builder<A>>` or the builder itself; convention ("don't call `build()` from inside the contributor") replaces the type-system signal.
- **Package flattened.** The `org.jwcarman.methodical.def`, `org.jwcarman.methodical.intercept`, and `org.jwcarman.methodical.param` subpackages are gone. All public and package-private types now live in a single `org.jwcarman.methodical` package. Imports like `org.jwcarman.methodical.intercept.MethodInterceptor` become `org.jwcarman.methodical.MethodInterceptor`; likewise for `ParameterInfo`, `ParameterResolver`, `MethodInvocation`, `MethodInterceptors`.
- **`methodical-autoconfigure` and `methodical-spring-boot-starter` modules removed.** Methodical now ships as a plain Java library with no Spring Boot coupling. The Maven coordinates `org.jwcarman.methodical:methodical-autoconfigure` and `org.jwcarman.methodical:methodical-spring-boot-starter` no longer exist. The BOM (`methodical-bom`) no longer declares those artifacts. Spring Boot consumers now wire beans themselves — see migration below.

### Migration

Construction (before):
```java
MethodInvokerFactory factory = new DefaultMethodInvokerFactory();
MethodInvoker<Req> invoker = factory.create(
    method, target, Req.class,
    cfg -> cfg.resolver(r).interceptor(i));
```

Construction (after):
```java
MethodInvoker<Req> invoker =
    MethodInvoker.builder(method, target, Req.class)
        .resolver(r)
        .interceptor(i)
        .build();
```

Spring Boot consumers (before — Spring Boot starter):
```xml
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-spring-boot-starter</artifactId>
  <version>0.7.0</version>
</dependency>
```

Spring Boot consumers (after — plain libraries + one `@Configuration` class you write yourself):
```xml
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-core</artifactId>
  <version>0.8.0</version>
</dependency>
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-jackson3</artifactId>
  <version>0.8.0</version>
</dependency>
<!-- optional -->
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-jakarta-validation</artifactId>
  <version>0.8.0</version>
</dependency>
```

```java
@Configuration
class MethodicalConfig {
  @Bean Jackson3ParameterResolver jsonResolver(ObjectMapper mapper) {
    return new Jackson3ParameterResolver(mapper);
  }

  @Bean @ConditionalOnBean(Validator.class)
  JakartaValidationInterceptor jakartaValidation(Validator validator) {
    return new JakartaValidationInterceptor(validator);
  }
}

// In the class that builds invokers, inject the beans above and call
//   MethodInvoker.builder(method, target, argType)
//       .resolver(jsonResolver)
//       .interceptor(jakartaValidation)
//       .build();
```

## [0.7.0] - 2026-04-19

### Breaking changes

- **`ParameterResolver<A>` SPI reshaped around per-parameter binding.** The old two-method interface (`boolean supports(ParameterInfo)` + `Object resolve(ParameterInfo, A)`) is replaced by a single method `Optional<Binding<A>> bind(ParameterInfo info)` that returns a pre-bound `ParameterResolver.Binding<A>` (nested type with signature `Object resolve(A argument)`). The resolver decides once, at invoker-build time, whether it applies to a given parameter and — if so — captures all per-parameter state (name, index, resolved type, annotations, reader/parser) into the returned `Binding`. Per-invocation dispatch calls `binding.resolve(argument)` directly, with no `ParameterInfo` traversal.
- **Jackson 2 / Jackson 3 / Gson resolvers updated to the new SPI.** `Jackson2ParameterResolver`, `Jackson3ParameterResolver`, and `GsonParameterResolver` now pre-construct their reader/type at `bind` time. Public constructors unchanged — users constructing these resolvers directly see no difference; users who implemented the interface themselves must rewrite against `bind(...) -> Optional<Binding<A>>`.
- **`ArgumentParameterResolver` now checks the `@Argument` annotation inside `bind(...)`.** The built-in `@Argument` resolver is no longer wired as a wildcard type-check — it only produces a `Binding` when the parameter carries `@Argument`. Behavior visible to callers is identical; internal dispatch order simplified.

### Changed

- **`DefaultMethodInvoker` holds a `List<ParameterResolver.Binding<? super A>>`** keyed by parameter index, rather than a list of resolvers paired with `ParameterInfo`. `resolveArguments(A)` walks the bindings and calls each with the invoker's argument — no `ParameterInfo` lookup, no resolver supports-check at call time.

### Migration

Before:
```java
public class HeaderResolver implements ParameterResolver<HttpRequest> {
  public boolean supports(ParameterInfo info) {
    return info.hasAnnotation(Header.class) && info.accepts(String.class);
  }
  public Object resolve(ParameterInfo info, HttpRequest req) {
    String name = info.annotation(Header.class).orElseThrow().value();
    return req.getHeader(name);
  }
}
```

After:
```java
public class HeaderResolver implements ParameterResolver<HttpRequest> {
  public Optional<Binding<HttpRequest>> bind(ParameterInfo info) {
    if (!info.hasAnnotation(Header.class) || !info.accepts(String.class)) {
      return Optional.empty();
    }
    final String name = info.annotation(Header.class).orElseThrow().value();
    return Optional.of(req -> req.getHeader(name));
  }
}
```

## [0.6.1] - 2026-04-19

### Changed

- **Interceptor chain execution flattened.** `DefaultMethodInvoker` now dispatches through a single per-call cursor object that plays the `MethodInvocation` role for every interceptor in the chain, replacing the previous per-step `MethodInvocation` + continuation-lambda allocations. Per-invocation object allocation drops from `1 + N` (one `MethodInvocation` and one captured lambda per interceptor) to `1` (the cursor), plus the unavoidable `Object[]` handed to `Method.invoke`. Retry semantics preserved — an interceptor calling `proceed()` more than once still re-runs the entire remaining chain on each call, via a saved/restored cursor index. When the interceptor list is empty, the cursor is skipped entirely and the reflective call fires directly. Public API surface unchanged.
- **`MethodInvocation.proceed()` javadoc** now documents the thread-affinity constraint: `proceed()` must be called on the same thread that received `intercept(...)`. Cross-thread continuation (handing the invocation to a worker pool and calling `proceed()` there) is not supported.

## [0.6.0] - 2026-04-19

### Breaking changes

- **`MethodValidator` / `MethodValidatorFactory` SPI removed from `methodical-core`.** Validation is no longer a first-class concern in the core module; it is now one of many `MethodInterceptor`s. Users who depended on `MethodValidator` directly must migrate to the interceptor SPI.
- **`MethodInvokerFactory.create(...)` overloads replaced.** The `List<ParameterResolver<? super A>> extraResolvers` parameter is gone; every `create(...)` now takes a `Consumer<MethodInvokerConfig<A>>` customizer that registers resolvers and interceptors. Migrate `List.of(r1, r2)` call sites to `cfg -> cfg.resolver(r1).resolver(r2)`.
- **`DefaultMethodInvokerFactory` is stateless.** Its two constructors (`DefaultMethodInvokerFactory(List<ParameterResolver<?>>)` and `DefaultMethodInvokerFactory(List<ParameterResolver<?>>, MethodValidatorFactory)`) have been removed in favor of a single no-arg constructor. Any resolver previously registered at factory construction must now be registered per-invoker via the customizer. The factory no longer holds any ambient state beyond the built-in `@Argument` fallback.
- **`JakartaMethodValidator` / `JakartaMethodValidatorFactory` removed.** Replaced by a single `JakartaValidationInterceptor` class in `methodical-jakarta-validation`. Wire it via `cfg.interceptor(new JakartaValidationInterceptor(validator))` on each invoker.
- **Spring Boot auto-configuration simplified.** `MethodicalAutoConfiguration` now provides a bare `MethodInvokerFactory` bean (no factory-level resolver wiring). `JakartaValidationAutoConfiguration` provides a `JakartaValidationInterceptor` bean when `jakarta.validation.Validator` is present. Callers attach context beans to individual invokers via the customizer — nothing is auto-wired into every invoker.

### Added

- **`MethodInterceptor<A>` SPI** in `methodical-core` — a single-method functional interface `Object intercept(MethodInvocation<? extends A> invocation)`. Interceptors observe the `MethodInvocation` and call `invocation.proceed()` to continue the chain; they may short-circuit, throw, wrap, retry (via repeated `proceed()` calls), or transform the return value.
- **`MethodInvocation<A>`** — view of a single invocation passed to each interceptor: `method()`, `target()`, `argument()`, `resolvedParameters()` (defensive copy on each call), and `proceed()`.
- **`MethodInvokerConfig<A>`** — per-invoker configuration surface with `resolver(ParameterResolver<? super A>)` and `interceptor(MethodInterceptor<? super A>)` builder-style methods. Passed to the customizer lambda in `MethodInvokerFactory.create(...)`.
- **`MethodInterceptors` helpers** — static factory methods for common patterns: `before(Consumer)`, `onSuccess(BiConsumer)`, and `scopedValue(ScopedValue<T>, Function<..., Optional<T>>)` for binding a `ScopedValue` around the chain.
- **`MethodInvocation.of(...)`** — public static factory for constructing invocations directly in tests or custom dispatch code.
- **`JakartaValidationInterceptor`** — direct replacement for the removed Jakarta validator SPI. Implements `MethodInterceptor<Object>` so it can be registered against any `MethodInvokerConfig<A>`. Performs parameter and return-value validation; skips static methods and null targets; honors `@ValidationGroups` from method or class.

### Changed

- **Interceptor chain order is strictly registration order.** The first interceptor added via `cfg.interceptor(...)` is the outermost (runs first); the last added runs closest to the reflective method call. No priority, no reordering.
- **`DefaultMethodInvoker` precomputes the chain at construction time.** Interceptor wrapping happens once per invoker, not per invocation. Per-call cost is one `MethodInvocation` allocation per interceptor.

### Documentation

- README rewritten around the customizer pattern, with a new "Interceptors" section covering the SPI and the `MethodInterceptors` helpers.
- `docs/plans/2026-04-19-interceptors-design.md` — design document captured before implementation.

### Requirements

- Java 25+ (unchanged). The `MethodInterceptors.scopedValue` helper uses finalized `ScopedValue` APIs.

## [0.5.0] - 2026-04-18

### Added

- **`MethodValidatorFactory` / `MethodValidator` SPI** in `methodical-core` — optional hook called around every reflective method invocation. `MethodValidatorFactory.create(target, method)` is called once at `MethodInvoker` construction and returns a bound `MethodValidator` whose hot-path `validateParameters(args)` / `validateReturnValue(result)` methods have no per-call resolver overhead. `MethodValidatorFactory.NO_OP` is the canonical no-op singleton.
- **`methodical-jakarta-validation` module** — Jakarta Bean Validation integration. `JakartaMethodValidatorFactory` wraps a `jakarta.validation.Validator`; the resulting bound `JakartaMethodValidator` enforces constraint annotations (`@NotNull`, `@NotBlank`, `@Size`, `@Valid` cascades, etc.) on parameters and return values at every `MethodInvoker.invoke(...)`. Constraint violations surface as `jakarta.validation.ConstraintViolationException`.
- **`@ValidationGroups` annotation** — declare Jakarta validation groups for a method or class. Method-level wins over class-level; inherited through superclass chain and implemented interfaces (matching Spring's `@Validated` and Hibernate Validator conventions). Defaults to `{Default.class}` when absent.
- **Spring Boot auto-configuration** for validation. `MethodicalAutoConfiguration` gains a default `MethodValidatorFactory` bean (`NO_OP`). When `jakarta.validation.Validator` and a `Validator` bean are present, `JakartaValidationAutoConfiguration` registers a `JakartaMethodValidatorFactory` — adding `spring-boot-starter-validation` + `methodical-jakarta-validation` to a Spring Boot app is the full setup; no manual wiring.

### Changed

- **`DefaultMethodInvoker` now calls `method.setAccessible(true)` at construction.** Methodical can now invoke private and package-private methods, and public methods on non-public classes from outside the declaring package. Previously these threw `MethodInvocationException` wrapping `IllegalAccessException`. The `IllegalAccessException` catch block is retained for defense-in-depth (e.g., `SecurityManager` rejections) but is no longer reachable via normal access restrictions.

### Requirements

- `methodical-jakarta-validation` requires a Jakarta Bean Validation 3.x provider at runtime (e.g., Hibernate Validator 9.x, typically brought in via `spring-boot-starter-validation`).
- Modules consuming Java Platform Module System (`module-info.java`) must `opens` their target packages to `methodical-core`; without this, `setAccessible(true)` throws `InaccessibleObjectException` at `MethodInvoker` construction. Non-module-path consumers are unaffected.

## [0.4.0] - 2026-04-14

### Breaking changes

- **`ParameterInfo` record signature changed** from `(Parameter, int, String name, Class<?> resolvedType, Type genericType)` to `(Parameter, int, String name, TypeRef<?> type)`. The `resolvedType()` and `genericType()` accessors are preserved as derived methods, but destructuring patterns or direct component-order calls will break.
- **`@Argument` type mismatch now throws `ParameterResolutionException`** instead of `IllegalArgumentException`. Code catching `IllegalArgumentException` specifically must update.
- **Factory fails fast at `create(...)` time** with `ParameterResolutionException` when no resolver matches a parameter. Previously the parameter was silently passed as `null` at invoke time.
- **`ParameterResolver` dispatch is generic-aware.** A resolver declared for `ParameterResolver<Map<String,String>>` no longer matches an invoker with argument type `Map<String,Integer>`. Dispatch now uses full `TypeRef<?>` matching rather than raw-class assignability.

### Added

- **`TypeRef<A>`-based factory API.** `MethodInvokerFactory.create(...)` now has four overloads:
  - `create(Method, Object, Class<A>)`
  - `create(Method, Object, Class<A>, List<ParameterResolver<? super A>>)`
  - `create(Method, Object, TypeRef<A>)`
  - `create(Method, Object, TypeRef<A>, List<ParameterResolver<? super A>>)` *(primary)*
- **Per-invoker resolvers** — pass an `extraResolvers` list to `create(...)` to add resolvers that are tried ahead of the factory-level ones, scoped to a single invoker.
- **`ParameterInfo` ergonomics:**
  - `accepts(Class<?>)`, `accepts(TypeRef<?>)`, `accepts(Type)` — generic-aware assignability check against the parameter's declared type.
  - `annotation(Class<T>)` returns `Optional<T>`.
  - `hasAnnotation(Class<?>)` returns `boolean`.

### Changed

- **Consolidated reflection helpers on [specular](https://github.com/jwcarman/specular).** `org.jwcarman.methodical.reflect.Types` has been removed; methodical now depends on `org.jwcarman:specular` for `TypeRef` and type-variable resolution.
- **Detailed error messages** when the factory can't find a resolver: parameter name, declared type, method, argument type, and the list of resolvers tried.
- README overhauled with sections for `TypeRef`-based argument types, `@Argument` pass-through, per-invoker resolvers, and an expanded "Writing a custom resolver" guide.

### Removed

- `org.jwcarman.methodical.reflect.Types` — use specular's `TypeRef` helpers (`TypeRef.parameterType(...)`, `TypeRef.of(cls).typeArgument(...)`).

## [0.3.0] - 2026-04-10

### Added

- `@Argument` annotation — parameters annotated with `@Argument` receive the raw `invoke()` argument directly, bypassing parameter resolution. The argument type must be assignable to the parameter type.

## [0.2.1] - 2026-04-09

### Fixed

- Auto-configuration ordering — `Jackson3AutoConfiguration`, `Jackson2AutoConfiguration`, and `GsonAutoConfiguration` now declare `after=` ordering on their corresponding Spring Boot auto-configs. Without this, `@ConditionalOnBean(ObjectMapper.class)` could evaluate before the `ObjectMapper` bean existed, causing the parameter resolver to never be created.

### Changed

- Add `spring-boot-jackson` and `spring-boot-jackson2` as optional dependencies for type-safe `after` references.

## [0.2.0] - 2026-04-09

### Added

- `MethodicalException` — abstract base exception for all Methodical errors.
- `ParameterResolutionException` — thrown when a resolver fails to deserialize a parameter value.
- Exception hierarchy: `MethodicalException` ← `MethodInvocationException` (reflection/checked), `ParameterResolutionException` (deserialization).

### Changed

- `MethodInvocationException` now extends `MethodicalException` (was `RuntimeException`).
- All JSON resolvers (Jackson 2, Jackson 3, Gson) throw `ParameterResolutionException` on deserialization failure.

## [0.1.0] - 2026-04-09

### Added

- Initial release — pluggable reflection-based method invocation for Java.
- `MethodInvokerFactory` interface with `DefaultMethodInvokerFactory` implementation.
- `MethodInvoker<A>` functional interface — pre-built, zero per-call reflection overhead.
- `ParameterResolver<A>` SPI for pluggable argument resolution from any source type.
- `@Named` annotation for overriding parameter names used during resolution.
- `ParameterInfo` record with resolved generic types and parameter metadata.
- Jackson 3 parameter resolver (`methodical-jackson3`) — `tools.jackson.databind.JsonNode`.
- Jackson 2 parameter resolver (`methodical-jackson2`) — `com.fasterxml.jackson.databind.JsonNode`.
- Gson parameter resolver (`methodical-gson`) — `com.google.gson.JsonElement`.
- Spring Boot auto-configuration with classpath-based resolver detection.
- JSON resolvers registered at `Ordered.LOWEST_PRECEDENCE` as catch-all fallback.
- Runtime exceptions from invoked methods unwrapped and rethrown.
- Checked exceptions and reflection failures wrapped in `MethodInvocationException`.

[Unreleased]: https://github.com/jwcarman/methodical/compare/0.14.0...HEAD
[0.14.0]: https://github.com/jwcarman/methodical/releases/tag/0.14.0
[0.13.0]: https://github.com/jwcarman/methodical/releases/tag/0.13.0
[0.12.0]: https://github.com/jwcarman/methodical/releases/tag/0.12.0
[0.11.0]: https://github.com/jwcarman/methodical/releases/tag/0.11.0
[0.10.1]: https://github.com/jwcarman/methodical/releases/tag/0.10.1
[0.10.0]: https://github.com/jwcarman/methodical/releases/tag/0.10.0
[0.9.2]: https://github.com/jwcarman/methodical/releases/tag/0.9.2
[0.9.1]: https://github.com/jwcarman/methodical/releases/tag/0.9.1
[0.9.0]: https://github.com/jwcarman/methodical/releases/tag/0.9.0
[0.8.0]: https://github.com/jwcarman/methodical/releases/tag/0.8.0
[0.7.0]: https://github.com/jwcarman/methodical/releases/tag/0.7.0
[0.6.1]: https://github.com/jwcarman/methodical/releases/tag/0.6.1
[0.6.0]: https://github.com/jwcarman/methodical/releases/tag/0.6.0
[0.5.0]: https://github.com/jwcarman/methodical/releases/tag/0.5.0
[0.4.0]: https://github.com/jwcarman/methodical/releases/tag/0.4.0
[0.3.0]: https://github.com/jwcarman/methodical/releases/tag/0.3.0
[0.2.1]: https://github.com/jwcarman/methodical/releases/tag/0.2.1
[0.2.0]: https://github.com/jwcarman/methodical/releases/tag/0.2.0
[0.1.0]: https://github.com/jwcarman/methodical/releases/tag/0.1.0
