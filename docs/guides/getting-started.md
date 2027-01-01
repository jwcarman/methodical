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
      <version>0.16.1</version>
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
import java.lang.reflect.Method;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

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

### With Gson or Jackson 2

Only the resolver and the JSON type change. With Gson:

```java
// Dependencies: org.jwcarman.methodical:methodical-gson and com.google.code.gson:gson
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.lang.reflect.Method;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.gson.GsonParameterResolver;

Method method = GreetingService.class.getMethod("greet", String.class);
MethodInvoker<JsonElement> invoker =
    MethodInvoker.builder(method, new GreetingService(), JsonElement.class)
        .resolver(new GsonParameterResolver(new Gson()))
        .build();

Object result = invoker.invoke(JsonParser.parseString("{\"name\": \"World\"}"));
// "Hello, World!"
```

With Jackson 2, use `org.jwcarman.methodical.jackson2.Jackson2ParameterResolver` from
`methodical-jackson2`, and the `JsonNode` and `ObjectMapper` in `com.fasterxml.jackson.databind`.
[JSON Schema](json-schema.md) and schema validation need Jackson 3.

## Choose the method

An invoker calls the one `Method` you give it. Methodical doesn't look methods up by name, and
doesn't pick an overload from the arguments. Choose the overload with the parameter types, and build
one invoker for each method you call:

```java
Method byId = OrderService.class.getMethod("find", long.class);      // find(long id)
Method byName = OrderService.class.getMethod("find", String.class);  // find(String name)
```

- **A private method works too.** `getMethod` finds public methods only, so get it with
  `getDeclaredMethod`. In a named module, the package has to be open to
  Methodical.
- **A static method still needs a target.** Pass an instance of the class that declares it. `null`
  fails with a `NullPointerException`, and the `Class` object with an `IllegalArgumentException`.

## Call it asynchronously, or with a timeout

`invoke` runs the method on the calling thread and returns when the method does. Methodical has no
asynchronous call and no timeout. Run the whole call on a thread of your own:

```java
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
  Future<Object> call = executor.submit(() -> invoker.invoke(arguments));
  try {
    return call.get(5, TimeUnit.SECONDS);
  } catch (TimeoutException e) {
    call.cancel(true); // interrupts the method, which has to respond to that
    throw e;
  }
}
```

Closing the executor waits for the method, so one that ignores the interrupt still holds the caller
up. An exception from `invoke` arrives as the cause of an `ExecutionException`. Don't do this inside
an interceptor: `proceed()` has to run on the thread that called the interceptor.

A method that returns a `CompletableFuture` needs nothing special: `invoke` returns that future
without waiting for it.

## Reuse it

Build an invoker once and keep it. It holds no per-call state, so one invoker can serve
concurrent calls from many threads. `build()` returns a new, independent invoker each time,
so one builder can also produce several.

## Next

- [Parameter Resolution](parameter-resolution.md): how resolvers are chosen, generic argument
  types, `@Argument` and `@Named`.
- [Interceptors](interceptors.md): wrap the call with your own behavior.
- [Jakarta Bean Validation](jakarta-validation.md): validate parameters and return values.
