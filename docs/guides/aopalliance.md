# AOP Alliance Interceptors

`methodical-aopalliance` runs any AOP Alliance `org.aopalliance.intercept.MethodInterceptor`
as a Methodical interceptor. Spring's own interceptors then wrap a Methodical invocation
directly, with no Spring proxy:

- Spring Security's `@PreAuthorize`, `@PostAuthorize`, `@PreFilter` and `@PostFilter`
  interceptors;
- `TransactionInterceptor` (`@Transactional`);
- `CacheInterceptor` (`@Cacheable` and the rest);
- any interceptor you wrote against the AOP Alliance API.

## Add the dependency

```xml
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-aopalliance</artifactId>
</dependency>
```

The module compiles against the `org.aopalliance.intercept` interfaces but brings no jar of
its own for them. Spring ships those interfaces inside `spring-aop`, which every Spring
application that has these interceptors already has. Outside Spring, add
`aopalliance:aopalliance`, or whatever jar your framework puts them in.

## Adapt an interceptor

```java
MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, documentService, JsonNode.class)
        .resolver(new Jackson3ParameterResolver(objectMapper))
        .interceptor(AopAllianceInterceptors.adapt(
            AuthorizationManagerBeforeMethodInterceptor.preAuthorize()))
        .interceptor(AopAllianceInterceptors.adapt(
            new PreFilterAuthorizationMethodInterceptor()))
        .build();
```

`adapt` returns a `MethodInterceptor<A>` for any argument type, so one adapter can be shared
by invokers of every type. It sits in the chain like any other interceptor: the ones
registered before it run outside it, and the ones after it run inside its `proceed()`.

## What the AOP Alliance interceptor sees

The adapter hands the interceptor an `org.aopalliance.intercept.MethodInvocation` backed by
Methodical's invocation:

| AOP Alliance | Comes from |
|--------------|------------|
| `getMethod()` | `method()` |
| `getStaticPart()` | `method()` |
| `getThis()` | `target()` |
| `getArguments()` | `resolvedParameters()`, the same array on every call |
| `proceed()` | `proceed()`: the rest of the Methodical chain and the method call |

Spring Security looks up annotations from `getMethod()` and the class of `getThis()`, and its
expressions see the arguments by parameter name (`#owner`), so compile with `-parameters`
for those, as Spring itself requires.

### Changing the arguments

Changes an interceptor makes to the arguments reach the method:

- **Inside an argument.** `@PreFilter` removes elements from a collection argument. The
  method receives the same collection object, so it sees the filtered elements.
- **Replacing an argument.** An interceptor that stores a new value in `getArguments()[i]`
  replaces that argument. When its `proceed()` runs, the adapter sees the replaced element
  and continues the chain with `MethodInvocation.proceed(Object[])`. The interceptors after
  it and the method receive the new value.

Replacing an argument needs a Methodical invocation that supports `proceed(Object[])`. Every
invocation a `MethodInvoker` creates does; one built with `MethodInvocation.of(...)` does not,
and replacing an argument there throws `UnsupportedOperationException`.

## Exceptions

AOP Alliance lets an interceptor throw any `Throwable`; a Methodical interceptor throws only
unchecked exceptions. The adapter:

- lets a `RuntimeException` or an `Error` propagate unchanged. Spring Security's
  `AccessDeniedException` reaches the caller of `invoke(...)` as it is;
- wraps anything else (a checked exception) in a `MethodInvocationException`, the exception
  Methodical throws when the method itself throws a checked exception.

A checked exception from the method is already a `MethodInvocationException` by the time it
passes back through the AOP Alliance interceptor. The interceptor sees an unchecked exception
where a Spring proxy would have shown it the checked one. For `TransactionInterceptor` this
means the default rules roll back on it.

## Limits

The adapter gives the interceptor a plain `MethodInvocation`, not Spring's
`ProxyMethodInvocation`. Interceptors that need the proxy, such as Spring's
`ExposeInvocationInterceptor` or AspectJ-style advice bound with `@Aspect`, do not work
through it.
