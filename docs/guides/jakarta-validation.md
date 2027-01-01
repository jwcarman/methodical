# Jakarta Bean Validation

`methodical-jakarta-validation` validates an invoked method's parameters and return value
with standard Jakarta constraints: `@NotNull`, `@NotBlank`, `@Size`, `@Valid` cascades and
the rest. Validation is an [interceptor factory](interceptors.md#interceptor-factories),
`JakartaValidation`.

## Add the dependency

```xml
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-jakarta-validation</artifactId>
</dependency>
```

The module depends on the Jakarta Validation API only. You also need a provider at runtime,
such as Hibernate Validator.

## Attach it

```java
public User createUser(@NotBlank String name, @Valid @NotNull Address address) {
  // ...
}
```

```java
// Dependencies: org.jwcarman.methodical:methodical-jakarta-validation, and a provider such as
// org.hibernate.validator:hibernate-validator
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import org.jwcarman.methodical.jakarta.JakartaValidation;
import tools.jackson.databind.JsonNode;

Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
JakartaValidation validation = new JakartaValidation(validator);

MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, userService, JsonNode.class)
        .resolver(new Jackson3ParameterResolver(objectMapper))
        .interceptorFactory(validation)
        .build();
```

The interceptor it makes for each invoker validates the resolved parameters before it calls `proceed()`, and the return
value after the chain returns normally. Either check throws
`jakarta.validation.ConstraintViolationException` from `MethodInvoker.invoke(...)`, so an
invalid call never reaches the method.

It is a `MethodInterceptorFactory<Object>`, so one instance works with invokers of any argument
type and can be shared by all of them. Static methods are not validated: their interceptor lets
the call through unchecked.

### In a Spring Boot application

Add `spring-boot-starter-validation`, which brings Hibernate Validator and a `Validator`
bean. Methodical ships no auto-configuration, so declare the factory yourself and inject
it wherever you build invokers:

```java
@Bean
JakartaValidation jakartaValidation(Validator validator) {
  return new JakartaValidation(validator);
}
```

## Validation groups

To validate with particular groups, annotate the method or its class with
`@ValidationGroups`:

```java
interface OnCreate {}
interface OnUpdate {}

@ValidationGroups(OnCreate.class)
public User createUser(@NotBlank(groups = OnCreate.class) String email) { ... }

@ValidationGroups(OnUpdate.class)
public User updateUser(@Null(groups = OnCreate.class) @NotNull(groups = OnUpdate.class) Long id) { ... }
```

The interceptor looks for the groups in this order and uses the first it finds:

1. `@ValidationGroups` on the invoked method;
2. on a method it overrides, in a superclass (nearest first) and then in an interface;
3. on the target's class, its superclasses, then its interfaces.

With no `@ValidationGroups` anywhere, it validates the `jakarta.validation.groups.Default`
group, as plain Jakarta Validation does.

A supertype method counts only if the invoked method really overrides it: same name, and the
same parameter types once the supertype's type variables are resolved against the
implementing class. So `StringHandler.handle(String)` inherits groups from
`Handler<T>.handle(T)`, but an overload with different parameter types does not inherit
another overload's groups.

The groups are worked out once per invoker, when it is built.
