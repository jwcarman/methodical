# Exception Handling

Methodical's own exceptions extend `MethodicalException`, an abstract, unchecked base class.
Everything else that can come out of `invoke` either comes from your code or from the JDK.

## Methodical's exceptions

**`ParameterResolutionException`** means a parameter could not be supplied. It is thrown:

- by `build()`, when no resolver binds a parameter. The message lists the parameter, its
  type, the method, the argument type and every resolver tried;
- by `build()`, when an `@Argument` parameter's type cannot accept the invoker's argument
  type;
- by `invoke`, when a resolver cannot produce a value from the argument, for example when
  the JSON resolvers fail to deserialize a parameter.

At build time it means a configuration mistake. At call time it means bad input: catch it to
answer with a "bad request" style error.

**`MethodInvocationException`** wraps a failure of the call itself:

- the method threw a checked exception or an `Error`. The original is the cause;
- the reflective call was refused with an `IllegalAccessException`.

## What passes through unchanged

- **Runtime exceptions thrown by the method** are rethrown as they are, not wrapped.
- **Exceptions thrown by interceptors** propagate as they are.
- **`jakarta.validation.ConstraintViolationException`**, thrown by
  [`JakartaValidationInterceptor`](jakarta-validation.md), is not a `MethodicalException`,
  so you can handle it the way you handle Jakarta Validation failures elsewhere.
- **`IllegalArgumentException` from the reflective call**, if a resolver produces a value
  of the wrong type for the parameter. A `null` for a primitive parameter is caught before
  the call and reported as a `ParameterResolutionException` instead.

## Putting it together

```java
try {
  Object result = invoker.invoke(params);
} catch (ParameterResolutionException e) {
  // bad input: a parameter could not be deserialized
} catch (ConstraintViolationException e) {
  // bad input: a parameter failed validation
} catch (MethodInvocationException e) {
  // the method threw a checked exception or an Error (see e.getCause())
}
// runtime exceptions from the method propagate unchanged
```
