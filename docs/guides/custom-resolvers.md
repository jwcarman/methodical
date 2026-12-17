# Writing a Custom Resolver

A resolver has one job: given a parameter, decide at build time whether it applies and, if
it does, return a `Binding` that produces the parameter's value at call time.

```java
public class HeaderResolver implements ParameterResolver<HttpRequest> {

  @Override
  public Optional<Binding<HttpRequest>> bind(ParameterInfo info) {
    if (!info.hasAnnotation(Header.class) || !info.accepts(String.class)) {
      return Optional.empty();
    }
    final String headerName = info.annotation(Header.class).orElseThrow().value();
    return Optional.of(request -> request.getHeader(headerName));
  }
}
```

`bind` runs once per parameter, when the invoker is built. Do the expensive work there:
read annotations, look up types, build readers. The binding runs on every call, so keep it
to the least work that produces the value. Here the lambda captures `headerName` once, and
each call is a single `request.getHeader(headerName)`.

Return `Optional.empty()` for a parameter the resolver does not handle. The builder then asks
the next resolver. If no resolver binds a parameter, `build()` fails with a
`ParameterResolutionException`, so a resolver never needs to return a placeholder `null`
binding just to be safe.

## `ParameterInfo`

`bind` receives a `ParameterInfo` describing the parameter:

| Member | Gives you |
|--------|-----------|
| `name()` | the parameter's name: its `@Named` value if present, else its Java name |
| `index()` | its position in the method's parameter list, from 0 |
| `genericType()` | its full `Type`, with the target class's type variables substituted |
| `resolvedType()` | the erasure of that type, as a `Class`; never `null` |
| `type()` | the same type as a Specular `TypeRef` |
| `accepts(Class)`, `accepts(TypeRef)`, `accepts(Type)` | whether a value of that type can be assigned to the parameter, with generics taken into account |
| `hasAnnotation(Class)` | whether the parameter carries the annotation |
| `annotation(Class)` | the annotation, as an `Optional` |
| `parameter()` | the underlying `java.lang.reflect.Parameter` |

`accepts` asks "can I pass a value of this type to the parameter?", so
`info.accepts(String.class)` is true for a parameter declared as `String`, `CharSequence` or
`Object`.

## The argument type

The type parameter `A` of `ParameterResolver<A>` is the argument type passed to
`MethodInvoker.invoke(A)`. Builders accept a `ParameterResolver<? super A>`, so a resolver
written for a wider type serves narrower ones: a `ParameterResolver<Object>` that reads only
from `ParameterInfo` works with any invoker.

A resolver can also ignore the argument entirely and supply values from somewhere else, such
as a clock, a security context or a request-scoped holder:

```java
public class ClockResolver implements ParameterResolver<Object> {

  private final Clock clock;

  public ClockResolver(Clock clock) {
    this.clock = clock;
  }

  @Override
  public Optional<Binding<Object>> bind(ParameterInfo info) {
    if (!info.resolvedType().equals(Clock.class)) {
      return Optional.empty();
    }
    return Optional.of(argument -> clock);
  }
}
```

## Ordering

Resolvers are tried in the order they were registered, and the first binding wins. Register
specific resolvers, like the two above, before general ones. The bundled JSON resolvers bind
every parameter, so they belong last.

Parameters annotated with `@Argument` never reach your resolvers: the built-in `@Argument`
resolver is asked first and always binds them.

## Reporting bad input

If the binding cannot produce a value from the argument it was given, throw
`ParameterResolutionException`, with the parameter name in the message. Callers catch it to
tell bad input apart from failures inside the method. The bundled JSON resolvers do this when
deserialization fails.

## In a Spring application

Declare your resolver as a bean and pass it to the builders where you create invokers.
Methodical has no auto-configuration, so nothing registers it for you.
