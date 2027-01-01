---
description: "Wrap every method call with validation, tracing or your own logic, and build per-method interceptors once with interceptor factories."
---

# Interceptors

A `MethodInterceptor<A>` wraps the reflective call. It receives a `MethodInvocation` and
decides whether and when to call `proceed()`. That makes it the place for cross-cutting
behavior: timing, tracing, authorization, scoped values, validation, retries.

```java
import org.jwcarman.methodical.MethodInterceptor;
import org.jwcarman.methodical.MethodInvoker;

MethodInterceptor<Object> timing = invocation -> {
  long start = System.nanoTime();
  try {
    return invocation.proceed();
  } finally {
    metrics.record(invocation.method(), System.nanoTime() - start);
  }
};

MethodInvoker<Request> invoker =
    MethodInvoker.builder(method, target, Request.class)
        .interceptor(timing)
        .build();
```

Methodical registers no interceptors of its own: every one is opt-in.

## What an interceptor sees

`MethodInvocation<A>` gives an interceptor:

| Method | Returns |
|--------|---------|
| `method()` | the `Method` being invoked |
| `target()` | the object it is invoked on |
| `argument()` | the argument passed to `MethodInvoker.invoke` |
| `resolvedParameters()` | the parameter values the resolvers produced, in declaration order |
| `proceed()` | the result of the rest of the chain and the method call |

Parameters are bound lazily: the resolvers run the first time an interceptor calls
`resolvedParameters()`, or when the chain reaches the method. An interceptor that only reads
`argument()` therefore runs before anything is bound, which is how
[schema validation](json-schema.md#validating-arguments) checks the raw JSON. A binding failure,
such as a `ParameterResolutionException`, is thrown from `resolvedParameters()` or `proceed()`,
inside the chain, so the interceptors around it see it. With no interceptors, the parameters are
bound up front as before.

`resolvedParameters()` binds once per call and returns a fresh copy every time: changing the
array does not change what the method receives. If binding fails, the next call tries again, so
an interceptor that retries `proceed()` binds again too.

## Order

Interceptors run in registration order. The first one added is the outermost: it runs first
and sees the final result last. The last one added runs closest to the reflective call.

```java
MethodInvoker.builder(method, target, Request.class)
    .interceptor(tracing)    // outermost
    .interceptor(security)
    .interceptor(validation) // innermost, right around the method
    .build();
```

## Interceptor factories

An interceptor that prepares something for the method it wraps, such as a compiled schema or the
validation groups it reads from annotations, should not work it out on every call, nor keep a map
of methods. Register a `MethodInterceptorFactory` instead: `build()` calls it once, after binding
the parameters, with a `BoundMethod` (the method, the target type and the bound parameters), and
uses the interceptor it returns for that invoker.

```java
import org.jwcarman.methodical.MethodInterceptorFactory;
import org.jwcarman.methodical.MethodInvoker;

MethodInterceptorFactory<Object> timing = bound -> {
  String name = bound.method().getName();          // worked out once, at build time
  return invocation -> {
    long start = System.nanoTime();
    try {
      return invocation.proceed();
    } finally {
      metrics.record(name, System.nanoTime() - start);
    }
  };
};

MethodInvoker.builder(method, target, JsonNode.class)
    .resolver(json)
    .interceptorFactory(timing)
    .build();
```

A factory holds no state of any one invoker, so one instance can serve any number of builders,
and the interceptor it returns can keep what it prepared in final fields. Factories and plain
interceptors share one order: the first registered is the outermost. A plain interceptor is
simply a factory that always returns the same instance.

## Calling `proceed()`

An interceptor may call `proceed()`:

- **once**, the usual case, to continue the chain;
- **not at all**, to short-circuit: whatever it returns becomes the result of `invoke`;
- **more than once**, to retry: each call runs the remaining interceptors and the method
  again, with the same resolved parameters.

```java
MethodInterceptor<Object> retryOnce = invocation -> {
  try {
    return invocation.proceed();
  } catch (TransientFailureException e) {
    return invocation.proceed();
  }
};
```

Call `proceed()` on the thread that called your interceptor. Handing the invocation to
another thread and calling `proceed()` there is not supported. So an interceptor can't put a timeout
on the method: [run the whole call on another thread](getting-started.md#call-it-asynchronously-or-with-a-timeout)
instead.

## Built-in helpers

`MethodInterceptors` builds the common shapes for you:

- **`before(action)`** runs `action` with the invocation, then proceeds. If `action` throws,
  the method is not called and the exception propagates.
- **`onSuccess(action)`** proceeds, then runs `action` with the invocation and the result. If
  the chain throws, `action` is skipped.
- **`scopedValue(scopedValue, supplier)`** binds a `ScopedValue` around the rest of the chain.
  `supplier` computes the value from the invocation; when it returns `Optional.empty()` the
  chain runs without a binding.

```java
static final ScopedValue<String> TENANT = ScopedValue.newInstance();

MethodInvoker<Request> invoker =
    MethodInvoker.builder(method, target, Request.class)
        .interceptor(MethodInterceptors.before(inv -> audit.log(inv.method())))
        .interceptor(MethodInterceptors.scopedValue(
            TENANT, inv -> Optional.ofNullable(inv.argument().tenantId())))
        .build();
```

## Describing an invoker

`MethodInvoker.describe()` returns a `Descriptor` with the declaring class name, the method
name and the `toString()` of each interceptor, outermost first. It is meant for logs,
diagnostics and admin endpoints. Give your interceptors a readable `toString()` and they show
up there by name.

## Testing an interceptor

`MethodInvocation.of(method, target, argument, resolvedParameters, continuation)` builds an
invocation without an invoker. `continuation` is called each time the interceptor calls
`proceed()`, so a test can count calls or make the method fail. This one tests `retryOnce` from
[Calling `proceed()`](#calling-proceed), with JUnit and AssertJ:

```java
import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.jwcarman.methodical.MethodInvocation;

@Test
void tries_again_after_a_transient_failure() throws Exception {
  Method method = Object.class.getMethod("toString"); // the interceptor never looks at it
  AtomicInteger calls = new AtomicInteger();
  MethodInvocation<String> invocation =
      MethodInvocation.of(method, new Object(), "argument", new Object[0], () -> {
        if (calls.incrementAndGet() == 1) {
          throw new TransientFailureException();
        }
        return "done";
      });

  assertThat(retryOnce.intercept(invocation)).isEqualTo("done");
  assertThat(calls).hasValue(2);
}
```
