# Upgrading

## From 0.15 to 0.16

Only an `AnnotationLibrary` of your own stops compiling. `describe(element, schema)` replaces
`register`, `apply` and `complete`:

- Move what `apply` and `complete` do to `describe`. It is called for fields and getters too, and with
  each element that declares a property, so replace a text and keep the tighter of two limits.
- Drop what `register` did for fields, or move it to `configure` if only the generator can do it.
- `requires` takes an `AnnotatedElement`, and is asked about properties too.

[Your own annotations](json-schema.md#your-own-annotations) shows one. A few schemas say more than in 0.15; the
[changelog](https://github.com/jwcarman/methodical/blob/main/CHANGELOG.md) lists what changed.

## From 0.14 to 0.15

Most code needs one or two small edits. `methodical-schema` and `methodical-schema-validation`
are new in 0.15.0, so nothing about them affects an upgrade.

### What no longer compiles

**`JakartaValidationInterceptor` is now `JakartaValidation`**, and is registered with
`interceptorFactory`:

```java
// 0.14
.interceptor(new JakartaValidationInterceptor(validator))

// 0.15
.interceptorFactory(new JakartaValidation(validator))
```

**`ParameterResolutionException` takes a reason, not a message.** This matters only if you throw
it from a resolver of your own. Methodical writes the message; put your detail in the cause:

```java
// 0.14
throw new ParameterResolutionException("Bad date: " + text, e);

// 0.15
throw new ParameterResolutionException(Reason.INVALID, e);
```

`Reason` is `ParameterResolutionException.Reason`. To tell the caller what you expected, use
`new ParameterResolutionException(Reason.INVALID, "date", e)`.

### What compiles and behaves differently

Check any code that catches these exceptions or reads their messages:

| When | 0.14 | 0.15 |
|---|---|---|
| `build()` finds no resolver for a parameter, or an `@Argument` parameter can't take the argument | `ParameterResolutionException` | `MethodConfigurationException` |
| a primitive parameter has no value | `IllegalArgumentException` | `ParameterResolutionException` |
| the method itself throws a `MethodicalException`, for example from another invoker it calls | that exception | `MethodInvocationException`, with that exception as its cause |
| a JSON value can't be read | a message quoting the resolver's error | `Invalid value for argument 'n': expected integer`; the detail is in the cause |

Code that catches `MethodicalException`, the type they extend, still catches all of them.
[Exception Handling](exceptions.md) describes each one.

Two things change without an exception:

- **An `Optional` parameter with no value receives an empty `Optional`.** It received `null`. You can
  remove a `null` check on one. `OptionalInt`, `OptionalLong` and `OptionalDouble` are the same.
- **Interceptors run before parameters are bound.** The resolvers run when an interceptor first calls
  `resolvedParameters()`, or else just before the method. So a binding failure now passes through your
  interceptors, and one that times, logs or catches exceptions sees it. An invoker without
  interceptors is unchanged.

### If you import the BOM

`methodical-bom` manages Methodical's own modules only. It used to bring in Spring Boot's managed
versions too. If your build has started to complain about missing versions, import the BOM that
manages them, such as `spring-boot-dependencies`.

### Worth using

- [`requireValues()`](parameter-resolution.md#required-values) refuses a missing value for any
  parameter that isn't optional.
- `resolver.from(ToolCall::arguments)` replaces a hand-written wrapper around a JSON resolver.
- [JSON Schema](json-schema.md) describes a method's parameters and result, and can check arguments
  against that description before the method is called.
