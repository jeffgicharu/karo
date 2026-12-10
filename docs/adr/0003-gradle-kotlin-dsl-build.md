# 3. Gradle with the Kotlin DSL

- Status: accepted
- Date: 2026-12-10

## Context

Karo is a multi-module repository: several services, shared libraries and simulators, all built and
tested in CI on every push. We want one place for shared build rules, fast incremental builds on a
small laptop, and a JDK that comes from the build, not from whatever is installed on the machine.

## Decision

- Gradle 9 with the Kotlin DSL.
- Shared build rules live in convention plugins in `build-logic/`:
  - `karo.java-conventions`: toolchain, compiler flags, Spotless and test setup;
  - `karo.spring-service`: Boot plugin, actuator, metrics and build info;
  - `karo.java-library`.
- Every dependency version lives in one version catalog, `gradle/libs.versions.toml`. Spring
  versions come from the Spring Boot and Spring Cloud BOMs, imported as Gradle platforms.
- Java toolchains pin Java 21 for compiling and testing. The Gradle daemon itself is pinned to 21
  through `gradle/gradle-daemon-jvm.properties`, and the foojay resolver downloads a JDK when none
  is found.
- The build cache and the configuration cache are on by default.

## Alternatives considered

- **Maven.** It is very common in enterprise Java and simpler to read, but sharing build logic
  across many modules means parent POMs and plugin configuration repeated in each module.
  Incremental builds and the build cache are weaker, which matters on a four-core laptop and on
  metered CI minutes.
- **The Spring dependency-management plugin.** Gradle's native platform support does the same job
  with less magic, and works the same way for the Spring Cloud BOM.

## Consequences

- Contributors need only a JVM to run `./gradlew`; the wrapper and toolchains fetch the rest.
- Convention plugins are code. They are reviewed like code, and a mistake there affects every
  module.
- Kotlin DSL configuration is slower to compile than Groovy the first time. The configuration
  cache hides most of that afterwards.
