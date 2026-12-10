# 2. Java 21 and Spring Boot 4.2

- Status: accepted
- Date: 2026-12-10

## Context

The original brief asked for "Java 21 and the latest stable Spring Boot 3.x". When the project
started in December 2026:

- Spring Boot 3.5 was the last 3.x line (3.5.16). Its open-source support window was closing.
- Spring Boot 4.2.0 and Spring Cloud 2026.0.0 had shipped together on 19 November 2026, as a matched
  pair: Spring Cloud 2026.0 is built and tested against Boot 4.2.
- Spring Boot 4.1 had no Spring Cloud release train built against it, and we need Spring Cloud for
  the gateway.
- Java 25 was the newest LTS. Java 21 is still supported by every vendor well past this project's
  horizon.

A system that will run for years and be read by other engineers should not start on a line that is
already leaving support.

## Decision

- **Spring Boot 4.2.x with Spring Cloud 2026.0.x**, upgraded on patch releases as they come out.
- **Java 21** as the language level and runtime, provided through Gradle toolchains.

We move from the brief's 3.x on purpose. What the brief was after (Spring Boot, Spring Security,
Spring Kafka, Spring Data, Spring Cloud Gateway) is the same, and Boot 4 is where that ecosystem now
lives. The visible changes from 3.x are:

- smaller, per-technology starters (for example `spring-boot-starter-webmvc`, `-flyway`, `-kafka`);
- Jackson 3;
- Spring Framework 7 and Spring Security 7, with the Authorization Server now part of Spring
  Security;
- JSpecify null-safety annotations.

We stay on Java 21 rather than 25 because 21 is the version most Kenyan employers' platforms
standardise on today, and moving to 25 later is a one-line toolchain change.

## Alternatives considered

- **Spring Boot 3.5.** It matches the brief's wording, but it is the previous generation and leaves
  a migration to do almost immediately.
- **Spring Boot 4.1 with Spring Cloud 2025.1.** That train targets Boot 4.0. Running a Spring Cloud
  train against a Boot version it was not built for is a known source of subtle breakage.
- **Spring Boot 4.0.x with Spring Cloud 2025.1.x.** Mature and safe, but six months older for no
  benefit at the start of a project.

## Consequences

- Fewer blog posts and answers online cover Boot 4 than Boot 3, so we lean on the reference
  documentation.
- A few third-party libraries may lag Boot 4. Each is checked when it is added; springdoc-openapi
  3.x already supports it.
- Starting on a `.0` release means taking each patch release in the following months.
