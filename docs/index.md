---
description: "Build a MethodInvoker once, then call it with a JSON node, a map or a request: pluggable resolvers bind the parameters and interceptors wrap the call."
hide:
  - navigation
  - toc
---

<div class="jw-hero" markdown>

<p class="jw-hero__logo">
  <img src="assets/logo/invoke.svg#only-light" alt="" width="112" height="112">
  <img src="assets/logo/invoke-dark.svg#only-dark" alt="" width="112" height="112">
</p>

# Methodical

<p class="jw-hero__tagline">Reflective method invocation for Java, with pluggable parameter resolvers and interceptors.</p>

Java 25+ · no framework required · JSON, validation and your own resolvers

<p class="jw-hero__actions">
  <a class="md-button md-button--primary" href="guides/getting-started/">Get started</a>
  <a class="md-button" href="https://github.com/jwcarman/methodical">View on GitHub</a>
</p>

</div>

Frameworks that dispatch to user methods (JSON-RPC servers, MCP tool handlers, command
buses) all solve the same problem: take one incoming payload, turn it into the arguments a
`java.lang.reflect.Method` wants, call it, and wrap the call in cross-cutting behavior.
Methodical does that part.

```java
import java.lang.reflect.Method;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

ObjectMapper objectMapper = new ObjectMapper();
Method method = GreetingService.class.getMethod("greet", String.class);

MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, greetingService, JsonNode.class)
        .resolver(new Jackson3ParameterResolver(objectMapper))
        .build();

invoker.invoke(objectMapper.readTree("{\"name\": \"World\"}")); // "Hello, World!"
```

## Why

**The work happens once.** `build()` inspects every parameter, resolves its generic type
against the target class, and asks each resolver for a binding. A call to `invoke` then runs
only those prepared bindings and the reflective call: no annotation lookups, no type
resolution, no reader construction per call.

**Misconfiguration fails at build time.** If no resolver can supply a parameter, `build()`
throws a `MethodConfigurationException` that names the parameter, its type and every
resolver it tried. You find out when the invoker is built, not on the first request.

**Generics are real.** Argument and parameter types are carried as
[Specular](https://jwcarman.org/specular/) `TypeRef`s, so `Map<String, Object>` and
`Map<String, String>` are different types, and a type variable declared on a generic
superclass resolves to what the concrete target class bound it to.

**Cross-cutting behavior is a chain you own.** Interceptors wrap the call in registration
order. Timing, tracing, scoped values, authorization and Bean Validation are all just
interceptors; none is on by default.

<div class="grid cards" markdown>

-   **Getting Started**

    ---

    Add the dependency, build an invoker and call it.

    [Getting started →](guides/getting-started.md)

-   **Parameter Resolution**

    ---

    How resolvers are chosen, generic argument types, `@Argument` and `@Named`.

    [Parameter resolution →](guides/parameter-resolution.md)

-   **Interceptors**

    ---

    Wrap the reflective call with timing, tracing, retries or scoped values.

    [Interceptors →](guides/interceptors.md)

-   **Jakarta Bean Validation**

    ---

    Validate parameters and return values, with validation groups.

    [Validation →](guides/jakarta-validation.md)

</div>

## Modules

| Module | What it gives you |
|--------|-------------------|
| `methodical-core` | `MethodInvoker`, `ParameterResolver`, `MethodInterceptor`, `MethodInterceptors`, `@Argument`, `@Named` |
| `methodical-jackson3` | `Jackson3ParameterResolver`, binding parameters from a Jackson 3 (`tools.jackson`) `JsonNode` |
| `methodical-jackson2` | `Jackson2ParameterResolver`, binding parameters from a Jackson 2 (`com.fasterxml.jackson`) `JsonNode` |
| `methodical-gson` | `GsonParameterResolver`, binding parameters from a Gson `JsonElement` |
| `methodical-jakarta-validation` | `JakartaValidation` and `@ValidationGroups` |
| `methodical-schema` | `MethodSchemas`, JSON Schemas of an invoker's parameters and return type, and `JsonSchemas`, of any Java type (victools) |
| `methodical-schema-validation` | `SchemaValidation`, an interceptor factory that validates a JSON argument against that schema before binding (networknt) |
| `methodical-bom` | Bill of materials that keeps the module versions aligned |

Every module is a plain Java library with no Spring or other DI-framework dependency.
