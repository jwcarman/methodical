<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/logo/lockup-dark.svg">
    <img alt="Methodical" src="docs/assets/logo/lockup.svg" width="420">
  </picture>
</h1>

[![CI](https://github.com/jwcarman/methodical/actions/workflows/maven.yml/badge.svg)](https://github.com/jwcarman/methodical/actions/workflows/maven.yml)
[![Maven Central](https://img.shields.io/maven-central/v/org.jwcarman.methodical/methodical-core)](https://central.sonatype.com/namespace/org.jwcarman.methodical)
[![Javadoc](https://img.shields.io/badge/javadoc-API-blue)](https://jwcarman.org/methodical/api/latest/)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![Java](https://img.shields.io/badge/dynamic/xml?url=https://raw.githubusercontent.com/jwcarman/methodical/main/pom.xml&query=//*[local-name()='java.release']/text()&label=Java&color=orange)](https://github.com/jwcarman/methodical/blob/main/pom.xml)
[![CodeQL](https://github.com/jwcarman/methodical/actions/workflows/codeql.yml/badge.svg)](https://github.com/jwcarman/methodical/actions/workflows/codeql.yml)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/jwcarman/methodical/badge)](https://scorecard.dev/viewer/?uri=github.com/jwcarman/methodical)

[![Maintainability Rating](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=sqale_rating)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
[![Reliability Rating](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=reliability_rating)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
[![Security Rating](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=security_rating)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=jwcarman_methodical&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=jwcarman_methodical)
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
| `methodical-schema` | JSON Schemas of an invoker's parameters and return type, generated with victools |
| `methodical-schema-validation` | An interceptor that validates a JSON argument against that schema before binding (networknt) |
| `methodical-bom` | Bill of materials for dependency management |

All modules are plain Java libraries with no Spring or other DI-framework dependency.

## Quick Start

```xml
<dependency>
    <groupId>org.jwcarman.methodical</groupId>
    <artifactId>methodical-jackson3</artifactId>
    <version>0.16.1</version>
</dependency>
```

```java
import java.lang.reflect.Method;
import org.jwcarman.methodical.MethodInvoker;
import org.jwcarman.methodical.jackson3.Jackson3ParameterResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

ObjectMapper objectMapper = new ObjectMapper();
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

## Acknowledgements

Mutation testing runs on [PIT](https://pitest.org) with [Arcmutate](https://www.arcmutate.com),
which reports surviving mutants on every pull request. Arcmutate provides Methodical's licence free
of charge. Thank you.

## License

Methodical is licensed under the [Apache License, Version 2.0](LICENSE).
