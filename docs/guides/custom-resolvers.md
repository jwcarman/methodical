# Writing a Custom Resolver

A resolver has one job: given a parameter, decide at build time whether it applies and, if
it does, return a `Binding` that produces the parameter's value at call time.

```java
import java.util.Optional;
import org.jwcarman.methodical.ParameterInfo;
import org.jwcarman.methodical.ParameterResolver;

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
`MethodConfigurationException`, so a resolver never needs to return a placeholder `null`
binding just to be safe.

If a resolver claims a parameter it can't serve, such as a header parameter of a type it
can't convert to, throw `MethodConfigurationException` from `bind`, naming the parameter. The
invoker then fails to build, not on the first call.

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
import java.time.Clock;
import java.util.Optional;
import org.jwcarman.methodical.ParameterInfo;
import org.jwcarman.methodical.ParameterResolver;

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

A binding has three ways to say it has no usable value:

- return `null` when no value was sent;
- return `ParameterResolver.Binding.NULL` when a value was sent, and it binds to `null`;
- throw `ParameterResolutionException` with reason `INVALID` when the value sent can't be read.

The invoker turns the first two into `null` or the empty `Optional` for the method, or into a
`MISSING` or `NULL` failure for a parameter that needs a value. See
[Missing values](parameter-resolution.md#missing-values).

```java
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import org.jwcarman.methodical.MethodConfigurationException;
import org.jwcarman.methodical.ParameterInfo;
import org.jwcarman.methodical.ParameterResolutionException;
import org.jwcarman.methodical.ParameterResolver;

public class NumberHeaderResolver implements ParameterResolver<HttpServletRequest> {

  @Override
  public Optional<Binding<HttpServletRequest>> bind(ParameterInfo info) {
    if (!info.hasAnnotation(NumberHeader.class)) {
      return Optional.empty();
    }
    if (info.resolvedType() != int.class && info.resolvedType() != Integer.class) {
      throw new MethodConfigurationException(info, "@NumberHeader supports only int parameters");
    }
    String headerName = info.annotation(NumberHeader.class).orElseThrow().value();
    return Optional.of(request -> {
      String header = request.getHeader(headerName);
      if (header == null) {
        return null; // not sent
      }
      if (header.isBlank()) {
        return Binding.NULL; // sent, but empty
      }
      try {
        return Integer.valueOf(header.trim());
      } catch (NumberFormatException e) {
        throw new ParameterResolutionException(
            ParameterResolutionException.Reason.INVALID, "integer", e);
      }
    });
  }
}
```

Don't put a message in the exception: Methodical writes it, from the reason, the parameter's
name and what you expected, so it is safe to send back to the caller. Put your detail in the
cause. The invoker adds the method, the parameter and your resolver; see
[Exception Handling](exceptions.md).

## Testing a resolver

Build an invoker with the resolver and call it. Methodical has no test module, and you need no
mocks: a method in the test that returns its parameter shows what the resolver bound. This tests the
`ClockResolver` above, with JUnit and AssertJ:

```java
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodConfigurationException;
import org.jwcarman.methodical.MethodInvoker;

class ClockResolverTest {

  private final ClockResolver resolver = new ClockResolver(Clock.systemUTC());

  Clock clock(Clock clock) {
    return clock;
  }

  String text(String text) {
    return text;
  }

  private MethodInvoker.Builder<String> builder(String name, Class<?> type) throws Exception {
    return MethodInvoker.builder(
            getClass().getDeclaredMethod(name, type), this, String.class)
        .resolver(resolver);
  }

  @Test
  void binds_a_clock() throws Exception {
    Object bound = builder("clock", Clock.class).build().invoke("ignored");

    assertThat(bound).isEqualTo(Clock.systemUTC());
  }

  @Test
  void leaves_other_parameters_alone() throws Exception {
    MethodInvoker.Builder<String> builder = builder("text", String.class);

    assertThatThrownBy(builder::build).isInstanceOf(MethodConfigurationException.class);
  }
}
```

## In a Spring application

Declare your resolver as a bean and pass it to the builders where you create invokers.
Methodical has no auto-configuration, so nothing registers it for you.
