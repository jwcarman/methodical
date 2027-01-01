# Parameter Resolution

A `MethodInvoker<A>` turns one argument of type `A` into the full list of values its method
needs. Parameter resolvers do that work, one parameter at a time.

## How it works

Three types carry the whole design:

1. **`ParameterResolver<A>`** looks at one parameter and either declines it or returns a
   `ParameterResolver.Binding<A>` for it. A binding is a function from the call-time argument
   to that parameter's value.
2. **`MethodInvoker.Builder<A>`** collects resolvers and interceptors. Its `build()` method
   walks the method's parameters, asks the resolvers for a binding for each one, and stores
   the bindings. You get a builder from `MethodInvoker.builder(method, target, argumentType)`.
3. **`MethodInvoker<A>`** is the result. Each `invoke(argument)` call runs the stored
   bindings to produce the parameter values, then runs the interceptor chain and the
   reflective call.

Resolvers do their expensive work (type lookups, annotation reads, building a JSON reader) in
`bind`, which runs once per parameter at build time. Only the binding runs on every call.

### Which resolver supplies a parameter

For each parameter, `build()` first asks one built-in resolver, for
[`@Argument`](#argument-pass-through) parameters. If the parameter is not annotated with
`@Argument`, it then asks your resolvers in the order you registered them. The first one
whose `bind` returns a binding wins, and the rest are not asked.

If nothing binds a parameter, `build()` throws a `MethodConfigurationException`. Its message
names the parameter, its type, the method, the argument type and every resolver it tried, and
suggests `@Argument` or a matching resolver. An invoker that builds can always supply every
parameter.

!!! note "JSON resolvers bind every parameter"
    `Jackson3ParameterResolver`, `Jackson2ParameterResolver` and `GsonParameterResolver`
    never decline: each one binds every parameter it is asked about, by name or position.
    Resolvers registered after one of them are never consulted, so register narrower
    resolvers before the JSON resolver. `@Argument` parameters are not affected: they are
    settled before any of your resolvers is asked.

### Parameter types

Before asking the resolvers, the builder resolves each parameter's declared type against the
target object's class, using [Specular](https://jwcarman.org/specular/). A type variable that
the target's class hierarchy binds is replaced by its binding:

```java
abstract class Handler<T> {
  public abstract void handle(T input);
}

class StringHandler extends Handler<String> {
  @Override
  public void handle(String input) { ... }
}
```

Invoking `Handler.handle` on a `StringHandler` target, the parameter's type is `String`, not
`T`, so a JSON resolver deserializes the value as a `String`. A type variable the target's
class does not bind (a method's own `<T>`, for example) stays a variable; its erasure is its
first bound.

## Generic argument types

When the argument type itself is parameterized, pass a `TypeRef` instead of a `Class`, so the
builder knows the full type:

```java
MethodInvoker<Map<String, Object>> invoker =
    MethodInvoker.builder(method, target, new TypeRef<Map<String, Object>>() {})
        .build();
```

This matters wherever a parameter's type is compared with the argument type, such as
`@Argument` below. Methodical compares generic types with Java's own assignment rules:
`Map<String, String>` is **not** assignable to `Map<String, Object>` (generics are
invariant), but `HashMap<String, String>` **is** assignable to `Map<String, String>`.

## `@Argument` pass-through

Annotate a parameter with `@Argument` to receive the call-time argument itself, unchanged:

```java
public String process(@Argument Map<String, Object> raw) { ... }
```

The built-in resolver checks at build time that the parameter's type can accept the argument
type, and throws `MethodConfigurationException` if it cannot. The check is generic-aware, so
`@Argument Map<String, String> raw` is rejected when the argument type is
`Map<String, Object>`.

A parameter typed with a method's own type variable inside a type argument is rejected too,
just as `javac` would reject the assignment: `<T> void m(@Argument List<T> items)` does not
bind a `List<String>` argument. Declare the parameter with the concrete type
(`List<String>`), or bind the variable at class level (`class StringHandler extends
Handler<String>`).

The `@Argument` resolver runs before yours, so an annotated parameter always receives the
argument, even when a JSON resolver or another resolver that binds every parameter is
registered. Your resolvers are never asked about `@Argument` parameters.

!!! warning "Before 0.14.0"
    Up to 0.13.0 the `@Argument` resolver ran after the registered ones. With a JSON
    resolver registered, an `@Argument` parameter was looked up by name in the JSON and
    usually received `null`.

## An argument that carries the JSON

A framework often calls its methods with one argument holding the JSON and more besides: a tool
call and its arguments, a request and its body. The invoker's argument type is then the
framework's own, and each resolver takes from it what it needs. A JSON resolver needs the JSON,
so adapt it with `from(...)`, which says how to read the JSON out of the argument:

```java
import java.util.Optional;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.ParameterResolver;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import tools.jackson.databind.JsonNode;

record ToolCall(String requestId, JsonNode arguments) {}

ParameterResolver<ToolCall> json = new Jackson3ParameterResolver(mapper).from(ToolCall::arguments);
ParameterResolver<ToolCall> requestIds =
    info -> "requestId".equals(info.name()) ? Optional.of(ToolCall::requestId) : Optional.empty();

MethodInvoker<ToolCall> invoker =
    MethodInvoker.builder(method, target, ToolCall.class)
        .resolver(requestIds)
        .resolver(json)
        .build();

invoker.invoke(new ToolCall("req-1", arguments));
```

`from(...)` works on any resolver, not only the JSON ones. A `null` argument reaches the adapted
resolver as `null`, without calling the function. Methodical itself never reads the argument:
only resolvers do, so each says how it gets what it binds.

## Parameter name override

A parameter's name is its Java name, which needs the `-parameters` compiler flag (see
[Getting Started](getting-started.md#compile-with-parameters)). Use `@Named` to look a
parameter up under a different name:

```java
public String greet(@Named("user_name") String name) {
  return "Hello, " + name + "!";
}
```

`ParameterInfo.name()` returns `"user_name"`, so the JSON resolvers read the `user_name`
property instead of `name`.

### Your own naming annotation

If your framework has its own parameter annotation, register a `ParameterNameResolver` on
the builder so that annotation supplies the name:

```java
MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, target, JsonNode.class)
        .nameResolver(p -> Optional.ofNullable(p.getAnnotation(ToolParam.class))
            .map(ToolParam::value))
        .resolver(new Jackson3ParameterResolver(mapper))
        .build();
```

Name resolvers are tried in the order you register them, and the first name found wins.
When none returns a name, `@Named` is used, then the Java parameter name. Every resolver
sees the result as `ParameterInfo.name()`, so the JSON resolvers need no changes.

## Missing values

When a resolver produces `null` for a parameter, or `Binding.NULL` (a value was sent, and it
binds to `null`), methodical checks the parameter's type before calling the method:

| Parameter type | Receives |
|---|---|
| `Optional<T>` | `Optional.empty()` |
| `OptionalInt`, `OptionalLong`, `OptionalDouble` | the matching empty value |
| a primitive, such as `int` or `boolean` | nothing: the call fails with `ParameterResolutionException`, for example `No value for argument 'qty'` |
| anything else | `null`, or a `ParameterResolutionException` with [`requireValues()`](#required-values) |

This applies to every resolver, including your own, so a resolver can return `null` for
"no value" without knowing the parameter's type.

A failure's reason tells the two apart: `MISSING` when the resolver produced `null`, and
`NULL` when it produced `Binding.NULL`. The JSON resolvers return `Binding.NULL` for JSON
`null`, and for a value that reads as `null`, such as `""` for a `LocalDateTime`. So a caller
who sent `""` hears `Argument 'when' requires a value`, not that the argument is missing.

!!! warning "Before 0.15.0"
    Up to 0.14.0 a resolver's `null` reached the method unchanged. An `Optional` parameter
    received `null`, and a primitive parameter failed inside `Method.invoke` with an
    `IllegalArgumentException` that did not name the parameter.

## Default values

Methodical has no setting for a parameter's default value, and an annotation such as
`@Schema(defaultValue = "10")` only describes one: a missing argument isn't filled in from it.
Take an `Optional` and give the default in the method:

```java
import java.util.Optional;

public List<Order> recent(Optional<Integer> limit) { // {} and {"limit": null} both give 10
  return orders.newest(limit.orElse(10));
}
```

## Required values

By default a parameter of reference type, such as `String`, receives `null` when its value
is missing. Call `requireValues()` on the builder to refuse that instead:

```java
MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, target, JsonNode.class)
        .resolver(new Jackson3ParameterResolver(mapper))
        .requireValues()
        .build();
```

A missing value then fails before the method is called, with a
`ParameterResolutionException` naming the parameter: `No value for argument 'city'`.

A parameter opts out by being an `Optional` (it receives the empty value), or by carrying a
known `@Nullable` as a declaration or type-use annotation: JSpecify's, Jakarta's
(`jakarta.annotation`), JSR-305's (`javax.annotation`), Spring's, JetBrains', the Checker
Framework's, AndroidX's or SpotBugs'. Another annotation named `Nullable` does not count.
Primitives are always required.

`invoker.parameters()` reports the outcome for each parameter, as `BoundParameter.required()`
and `BoundParameter.nullable()`, along with the resolver that bound it. The
[JSON Schema](json-schema.md) module reads it to build its `required` list.

## Per-invoker configuration

Each invoker gets its own resolvers and interceptors, added on its builder:

```java
MethodInvoker<Request> invoker =
    MethodInvoker.builder(method, target, Request.class)
        .resolver(new SessionResolver())
        .resolver(new AuthResolver())
        .interceptor(new AuditInterceptor())
        .build();
```

Resolvers are tried in registration order and the first match wins. Interceptors run in
registration order, the first added outermost (see [Interceptors](interceptors.md)).

`resolver(...)` takes a `ParameterResolver<? super A>` and `interceptor(...)` a
`MethodInterceptor<? super A>`, so a resolver or interceptor written for a wider argument
type, such as `Object`, works with any invoker.

To share a standard set of resolvers or interceptors, write a method that takes the builder:

```java
static <A> void registerCommonInterceptors(MethodInvoker.Builder<A> builder) {
  builder.interceptor(new TracingInterceptor()).interceptor(new MdcInterceptor());
}

MethodInvoker.Builder<Request> builder =
    MethodInvoker.builder(method, target, Request.class).resolver(new SessionResolver());
registerCommonInterceptors(builder);
MethodInvoker<Request> invoker = builder.build();
```

Methodical has no DI-framework integration. In a Spring application, declare your resolvers
and interceptors as beans and pass them to the builders wherever you create invokers.
