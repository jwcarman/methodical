# Exception Handling

Methodical's own exceptions extend `MethodicalException`, an abstract, unchecked base class.
Everything else that can come out of `invoke` either comes from your code or from the JDK.

## Methodical's exceptions

**`MethodConfigurationException`** is thrown by `build()` when the method can't be invoked as
configured:

- no resolver binds a parameter. The message lists the parameter, its type, the method, the
  argument type and every resolver tried;
- an `@Argument` parameter's type cannot accept the invoker's argument type;
- a resolver rejects, in `bind`, a parameter it claimed;
- an interceptor factory can't set itself up for the method, as when `SchemaValidation` can't
  compile the method's [schema](json-schema.md).

It means the code is wrong, not the arguments, so its message is written for developers.
`method()` names the method, and `parameter()` names the parameter when the failure is about
one. It is never thrown by `invoke`.

**`ParameterResolutionException`** is thrown by `invoke` when a parameter's value can't be
resolved. Its `reason()` says why:

| Reason | Meaning | Message |
|---|---|---|
| `MISSING` | no value was produced | `No value for argument 'n'` |
| `NULL` | a value was sent, and it binds to `null`: JSON `null`, or `""` for a date | `Argument 'n' requires a value` |
| `INVALID` | a value was sent that the resolver can't read | `Invalid value for argument 'n': expected integer` |

`MISSING` and `NULL` only happen for parameters that need a value: primitives, and others under
[`requireValues()`](parameter-resolution.md#required-values).

Methodical writes the message itself, from the reason, the parameter's name and `expected()`,
and from nothing else. It never quotes the value sent or the resolver's own text, so you can
return it to whoever sent the arguments. The detail, such as Jackson's exception, is the cause.

The invoker fills in where it happened:

- `method()`: the invoker's method;
- `parameter()`: the parameter, whose `name()` is the name the caller used;
- `resolver()`: the resolver that bound it, the very instance you registered. For
  `resolver.from(...)`, that's the adapter `from` returned, not the resolver inside it;
- `expected()`: what the resolver expected, when it says. The Jackson resolvers give the JSON
  type, such as `integer`, but only when the value sent has a different JSON type. For
  `99999999999` sent for an `int`, "expected integer" would mislead, so they leave it empty.

**`MethodInvocationException`** wraps a failure of the call itself:

- the method threw a checked exception or an `Error`. The original is the cause;
- the method threw a `MethodicalException`, such as a `ParameterResolutionException` from
  another invoker it called. The original is the cause;
- the reflective call was refused with an `IllegalAccessException`.

## Whose fault is it?

A `ParameterResolutionException` from `invoke` is always about this invoker's own parameters:
a failure inside the method's body, even from the same invoker called recursively, arrives
wrapped in `MethodInvocationException`. But not every parameter comes from the caller. A
context parameter whose resolver yields nothing also fails with `MISSING`. So check
`resolver()`: if it's the resolver that reads the caller's arguments, the caller sent something
wrong. Otherwise your own code is.

```java
ParameterResolver<ToolCall> json = new Jackson3ParameterResolver(mapper).from(ToolCall::arguments);
// ... register json on the invoker ...

try {
  return invoker.invoke(call);
} catch (ParameterResolutionException e) {
  if (e.resolver().orElse(null) == json) {
    return badRequest(e.getMessage()); // safe to send back
  }
  throw e; // a context parameter had no value: a bug
}
```

One limit: a resolver or an interceptor that calls another invoker isn't the method body, so its
failure isn't wrapped. It keeps the inner invoker's `method()`, `parameter()` and `resolver()`,
because an invoker never overwrites them. If the inner invoker shares the outer one's resolver
instance, the check above can't tell the two apart.

## What passes through unchanged

- **Runtime exceptions thrown by the method**, other than `MethodicalException`s, are rethrown
  as they are, not wrapped.
- **Exceptions thrown by interceptors** propagate as they are.
- **`jakarta.validation.ConstraintViolationException`**, thrown by
  [`JakartaValidation`](jakarta-validation.md), is not a `MethodicalException`,
  so you can handle it the way you handle Jakarta Validation failures elsewhere.
- **`IllegalArgumentException` from the reflective call**, if a resolver produces a value
  of the wrong type for the parameter. A `null` for a primitive parameter is caught before
  the call and reported as a `ParameterResolutionException` instead.

## Putting it together

```java
import jakarta.validation.ConstraintViolationException;
import org.jwcarman.methodical.MethodInvocationException;
import org.jwcarman.methodical.ParameterResolutionException;

try {
  Object result = invoker.invoke(params);
} catch (ParameterResolutionException e) {
  // a parameter could not be resolved: see e.reason() and e.resolver()
} catch (ConstraintViolationException e) {
  // bad input: a parameter failed validation
} catch (MethodInvocationException e) {
  // the method threw a checked exception, an Error or a Methodical failure (see e.getCause())
}
// other runtime exceptions from the method propagate unchanged
```
