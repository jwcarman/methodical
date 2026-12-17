# Native Image

Methodical ships no GraalVM native-image metadata (`META-INF/native-image/`) and no Spring
AOT hints, and it does not need to. This page explains why, and what the code that uses
methodical must register instead.

## What methodical does reflectively

Methodical's job is to invoke methods it is handed. Building an invoker reads the method's
parameters (their names, annotations and generic types), and invoking it calls
`Method.invoke` on your target. Methodical's own classes are never looked up by name and
never loaded through `ServiceLoader`, so a native image needs no hints for them.

The methods you invoke are a different matter. They belong to your application, or to the
framework that found them (an MCP server, a JSON-RPC dispatcher), and only that code knows
which ones they are.

## What the caller registers

The code that decides which methods to invoke must register, for each of them:

- **an `INVOKE` reflection hint on the method**, so the reflective call is allowed in the
  native image. Parameter names, annotations such as `@Named` and `@Argument`, and generic
  parameter types are then available too;
- **binding hints for every parameter type and the return type**, so the JSON library
  (Jackson or Gson) can construct and read them.

In Spring, a `BeanRegistrationAotProcessor` that walks each annotated method and registers
`ExecutableMode.INVOKE` plus `BindingReflectionHints` for its parameter and return types does
both. mocapi's services AOT processor and ripcurl's JSON-RPC service AOT processor follow this
pattern.

If you use `methodical-jakarta-validation`, the validation provider also reads the
constraints on those methods and types reflectively. Check your provider's native-image
support for what it needs registered.

## When methodical would need its own hints

Methodical would have to ship metadata only if one of these changed:

1. **It introduced its own annotation that users put on methods to expose them.** It would
   then ship an AOT processor that walks those methods and registers the hints above itself.
2. **A JSON resolver started serializing an internal type of methodical's**, such as a
   wrapper record. That type would need binding hints.
3. **It started discovering implementations through `ServiceLoader`.** Each implementation
   would need a reflection hint.

None of these applies today.

## Verifying

Build a native image of an application that invokes methods through methodical, with the
hints above in place, and call at least one method through the full path: JSON resolver,
interceptors and the reflective call. If a hint is missing, the native image's error names
the class or method that lacks it.
