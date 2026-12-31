---
description: "Add Methodical, build your first MethodInvoker and call a method with JSON arguments."
---

# Getting Started

Methodical needs Java 25 or later.

## Add the dependency

Import the BOM so every methodical module stays on the same version, then add the modules
you use. This example binds parameters from Jackson 3 JSON, so it takes
`methodical-jackson3`, which brings in `methodical-core`.

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.jwcarman.methodical</groupId>
      <artifactId>methodical-bom</artifactId>
      <version>0.15.1</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>org.jwcarman.methodical</groupId>
    <artifactId>methodical-jackson3</artifactId>
  </dependency>
  <dependency>
    <groupId>tools.jackson.core</groupId>
    <artifactId>jackson-databind</artifactId>
    <version>${jackson.version}</version>
  </dependency>
</dependencies>
```

The JSON modules declare their JSON library with `provided` scope, so your application
brings its own. Add `tools.jackson.core:jackson-databind` too, unless something you already
depend on (Spring Boot 4, for example) supplies it.

Use `methodical-jackson2` (with `com.fasterxml.jackson.core:jackson-databind`) or
`methodical-gson` (with `com.google.code.gson:gson`) for Jackson 2 or Gson instead, or
`methodical-core` alone if you write your own resolvers.

## Compile with `-parameters`

JSON resolvers look parameters up by name. Java only keeps parameter names in the class file
when the code is compiled with `-parameters`; without it every parameter is called `arg0`,
`arg1` and so on. Turn it on for the code whose methods you invoke:

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-compiler-plugin</artifactId>
  <configuration>
    <parameters>true</parameters>
  </configuration>
</plugin>
```

Spring Boot's parent POM already sets it. If you cannot change the compiler flags, name each
parameter with [`@Named`](parameter-resolution.md#parameter-name-override).

## Build an invoker

A `MethodInvoker<A>` is a prepared handle for one method on one target object. `A` is the
type of the single argument you will pass to `invoke`: here a `JsonNode`.

```java
public class GreetingService {
  public String greet(String name) {
    return "Hello, " + name + "!";
  }
}
```

```java
ObjectMapper objectMapper = new ObjectMapper();
GreetingService greetingService = new GreetingService();
Method method = GreetingService.class.getMethod("greet", String.class);

MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, greetingService, JsonNode.class)
        .resolver(new Jackson3ParameterResolver(objectMapper))
        .build();
```

`build()` does the reflective work once: it resolves each parameter's type and picks the
resolver that will supply it. If any parameter has no resolver, `build()` throws a
`MethodConfigurationException` straight away.

## Invoke it

```java
Object result = invoker.invoke(objectMapper.readTree("{\"name\": \"World\"}"));
// "Hello, World!"
```

The JSON resolvers accept both shapes that JSON-RPC uses for parameters:

- an **object**, matched by parameter name: `{"name": "World"}`;
- an **array**, matched by position: `["World"]`.

A parameter whose value is missing, or is JSON `null`, receives `null`. So does every
parameter when the whole argument is `null`. Two kinds of parameter are handled differently
(see [Missing values](parameter-resolution.md#missing-values)):

- an `Optional`, `OptionalInt`, `OptionalLong` or `OptionalDouble` parameter receives the
  empty value;
- a primitive parameter cannot hold `null`, so the call fails with a
  `ParameterResolutionException` that names it. Declare it with the wrapper type, such as
  `Integer`, if the value is optional.

A value the resolver can't read, such as `"three"` for an `int`, also fails with a
`ParameterResolutionException`, whose message is safe to send back to the caller. See
[Exception Handling](exceptions.md).

`invoke` returns whatever the method returns, or `null` for a `void` method.

## Reuse it

Build an invoker once and keep it. It holds no per-call state, so one invoker can serve
concurrent calls from many threads. `build()` returns a new, independent invoker each time,
so one builder can also produce several.

## Next

- [Parameter Resolution](parameter-resolution.md): how resolvers are chosen, generic argument
  types, `@Argument` and `@Named`.
- [Interceptors](interceptors.md): wrap the call with your own behavior.
- [Jakarta Bean Validation](jakarta-validation.md): validate parameters and return values.
