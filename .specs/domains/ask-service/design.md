# ask-service — Design (as-built)

> Path `services/ask-service/`, unreleased, grounded on the branch of `v1-search`, 2026-12-31.

## Stack

Java 25, Spring Boot 4.2.0 (webmvc, validation, actuator, JDBC, Flyway), PostgreSQL driver, Micrometer Prometheus registry. Tests: JUnit 5,
Testcontainers, ArchUnit, jqwik (`services/ask-service/pom.xml`). Image: multi-stage, layered jar, Temurin 25 JRE, non-root (`services/ask-service/Dockerfile`).

## Behaviour

- **Store:** the text is cut into chunks, embedded in batches of 16 and written in one transaction, in place of the older version. No
  database connection is held while embedding. A chunk that is too long for the model is halved. All embedding of one PUT ends within 50 s.
- **Search:** the question is embedded, and Postgres returns the nearest chunks by cosine distance over an HNSW index.
- **Ask:** search, then a place in the queue, then the model, then the stream. One question uses the model and three may wait. Each question has a
  virtual thread; when its client leaves, that thread is interrupted, which ends the waiting or hangs up on the model and frees the place.
  Before the first word a comment line goes out every 5 s, because only a write shows that a client left.
- **Failures:** an embedder that does not answer gives 503 and leaves the stored version. Log lines and problem details never hold document or question text.

The layers `domain/`, `application/`, `adapter/`, `config/` are described in the design spec (`docs/superpowers/specs/2026-12-30-rag-design.md:241-248`) and enforced by
`services/ask-service/src/test/java/org/poc/rag/ask/ArchitectureTest.java`. A layer's rule applies from the first class in it.

## Public interface

- **HTTP**: `PUT`, `GET`, `DELETE /api/documents/{id}` and `POST /api/search`; `POST /api/ask` as `text/event-stream` with `sources`, `token` and `done` or `error`; errors are ProblemDetail. Actuator health and Prometheus metrics
  inside the compose network only.
- **Metrics**: `rag_embed_seconds` and `rag_db_seconds`, tagged `operation=store` or `search`; `rag_chunks_halved_total`; `rag_ask_queue_seconds`,
  `rag_ask_first_word_seconds`, `rag_ask_answer_seconds`, `rag_ask_tokens_per_second`, `rag_ask_passages` and `rag_ask_questions_total` by outcome.

## Data

Database `ask_service`: `document` and `chunk` (`services/ask-service/src/main/resources/db/migration/V1__documents.sql`). Vectors have 384 dimensions.

## Config / ports

Addresses, time limits, relevance floor and queue length: the records in `services/ask-service/src/main/java/org/poc/rag/ask/config/`. Datasource from the environment (`releases/compose.template.yml:25-27`). Port in [`system/architecture.md`](../../system/architecture.md). Limits: `releases/compose.template.yml:31-32`.
