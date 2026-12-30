# ask-service — Design (as-built)

> Path `services/ask-service/`, unreleased, grounded on `f7141d4` 2026-12-30.

## Stack

Java 25, Spring Boot 4.2.0 (webmvc, validation, actuator, JDBC, Flyway), PostgreSQL driver, Micrometer Prometheus registry. Tests: JUnit 5,
Testcontainers, ArchUnit, jqwik (`services/ask-service/pom.xml`). Image: multi-stage, layered jar, Temurin 25 JRE, non-root (`services/ask-service/Dockerfile`).

## Behaviour

An empty service. The layers `domain/`, `application/`, `adapter/`, `config/` are described in the design spec (`docs/superpowers/specs/2026-12-30-rag-design.md:241-248`) and enforced by
`services/ask-service/src/test/java/org/poc/rag/ask/ArchitectureTest.java`. Its layer rules are ignored until the first domain class; a test then fails until all are switched on.

## Public interface

- **HTTP**: actuator health and Prometheus metrics, inside the compose network only.

## Data

Database `ask_service`, without tables or migrations.

## Config / ports

Datasource from the environment (`releases/compose.template.yml:23-28`). Port in [`system/architecture.md`](../../system/architecture.md). Limits: `releases/compose.template.yml:29-30`.
