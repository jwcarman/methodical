# Jakarta Bean Validation

`methodical-jakarta-validation` validates an invoked method's parameters and return value
with standard Jakarta constraints: `@NotNull`, `@NotBlank`, `@Size`, `@Valid` cascades and
the rest. Validation is an interceptor, `JakartaValidationInterceptor`.

## Add the dependency

```xml
<dependency>
  <groupId>org.jwcarman.methodical</groupId>
  <artifactId>methodical-jakarta-validation</artifactId>
</dependency>
```

The module depends on the Jakarta Validation API only. You also need a provider at runtime,
such as Hibernate Validator.

## Attach the interceptor

```java
public User createUser(@NotBlank String name, @Valid @NotNull Address address) {
  // ...
}
```

```java
Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
JakartaValidationInterceptor validation = new JakartaValidationInterceptor(validator);

MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, userService, JsonNode.class)
        .resolver(new Jackson3ParameterResolver(objectMapper))
        .interceptor(validation)
        .build();
```

The interceptor validates the resolved parameters before it calls `proceed()`, and the return
value after the chain returns normally. Either check throws
`jakarta.validation.ConstraintViolationException` from `MethodInvoker.invoke(...)`, so an
invalid call never reaches the method.

It is a `MethodInterceptor<Object>`, so one instance works with invokers of any argument type
and can be shared by all of them. Static methods are not validated: the interceptor lets the
call through unchecked.

### In a Spring Boot application

Add `spring-boot-starter-validation`, which brings Hibernate Validator and a `Validator`
bean. Methodical ships no auto-configuration, so declare the interceptor yourself and inject
it wherever you build invokers:

```java
@Bean
JakartaValidationInterceptor jakartaValidationInterceptor(Validator validator) {
  return new JakartaValidationInterceptor(validator);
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

The groups for each method and target class are worked out once and cached in the
interceptor.
