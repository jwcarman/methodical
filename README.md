<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/logo/lockup-dark.svg">
    <img alt="Methodical" src="docs/assets/logo/lockup.svg" width="420">
  </picture>
</h1>

[![CI](https://github.com/jwcarman/methodical/actions/workflows/maven.yml/badge.svg)](https://github.com/jwcarman/methodical/actions/workflows/maven.yml)
[![CodeQL](https://github.com/jwcarman/methodical/actions/workflows/github-code-scanning/codeql/badge.svg)](https://github.com/jwcarman/methodical/actions/workflows/github-code-scanning/codeql)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![Java](https://img.shields.io/badge/dynamic/xml?url=https://raw.githubusercontent.com/jwcarman/methodical/main/pom.xml&query=//*[local-name()='java.version']/text()&label=Java&color=orange)](https://openjdk.org/)
[![Maven Central](https://img.shields.io/maven-central/v/org.jwcarman.methodical/methodical-core)](https://central.sonatype.com/artifact/org.jwcarman.methodical/methodical-core)

[![Maintainability Rating](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=sqale_rating)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
[![Reliability Rating](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=reliability_rating)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
[![Security Rating](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=security_rating)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
[![Vulnerabilities](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=vulnerabilities)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
[![Mutation testing](https://img.shields.io/endpoint?style=flat&url=https%3A%2F%2Fbadge-api.stryker-mutator.io%2Fgithub.com%2Fjwcarman%2Fmethodical%2Fmain)](https://dashboard.stryker-mutator.io/reports/github.com/jwcarman/methodical/main)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=coverage)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)

Reflective method invocation for Java 25+, with pluggable parameter resolvers and interceptors. Build a `MethodInvoker` for a method once, and methodical works out each parameter's type and picks the resolver that will supply it up front, failing fast if none can. Each call then turns one argument (a JSON node, a map, a request) into the method's parameters and runs the call through the interceptor chain you configured: validation, tracing, scoped values or your own.

**Documentation: [jwcarman.org/methodical](https://jwcarman.org/methodical/)**

## Modules

| Module | Description |
|--------|-------------|
| `methodical-core` | Core API: `MethodInvoker<A>`, `MethodInvoker.Builder<A>`, `ParameterResolver<A>`, `MethodInterceptor<A>`, `@Named`, `@Argument` |
| `methodical-jackson3` | Jackson 3 (`tools.jackson`) parameter resolver |
| `methodical-jackson2` | Jackson 2 (`com.fasterxml.jackson`) parameter resolver |
| `methodical-gson` | Gson parameter resolver |
| `methodical-jakarta-validation` | Jakarta Bean Validation interceptor (`@NotNull`, `@NotBlank`, etc. on invoked-method parameters and return values) |
| `methodical-aopalliance` | Runs AOP Alliance interceptors (Spring Security's `@PreAuthorize`/`@PreFilter`, `TransactionInterceptor`, `CacheInterceptor`) as Methodical interceptors, without a Spring proxy |
| `methodical-bom` | Bill of materials for dependency management |

All modules are plain Java libraries with no Spring or other DI-framework dependency. `methodical-aopalliance` compiles against the AOP Alliance interfaces and leaves the jar that holds them to your application.

## Quick Start

```xml
<dependency>
    <groupId>org.jwcarman.methodical</groupId>
    <artifactId>methodical-jackson3</artifactId>
    <version>0.14.0</version>
</dependency>
```

```java
Method method = GreetingService.class.getMethod("greet", String.class);
MethodInvoker<JsonNode> invoker =
    MethodInvoker.builder(method, greetingService, JsonNode.class)
        .resolver(new Jackson3ParameterResolver(objectMapper))
        .build();

Object result = invoker.invoke(objectMapper.readTree("{\"name\": \"World\"}"));  // "Hello, World!"
```

See [Getting Started](https://jwcarman.org/methodical/guides/getting-started/) for the JSON library dependency, the `-parameters` compiler flag, and the guides for resolvers, interceptors, validation and exception handling.

## Changelog

See [CHANGELOG.md](CHANGELOG.md).
