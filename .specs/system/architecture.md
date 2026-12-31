# rag — Architecture

> Grounded on `f7141d4` 2026-12-30. Authority: ADRs in [`docs/adr/`](../../docs/adr/), then the design spec
> [`docs/superpowers/specs/2026-12-30-rag-design.md`](../../docs/superpowers/specs/2026-12-30-rag-design.md). Where this summarises, the source wins.

## Overview

A public system-design lab: an assistant that answers from a company's documents and cites its sources, grown in measured stages (`docs/superpowers/specs/2026-12-30-rag-design.md:250-262`).
Built so far: storing documents, finding passages by meaning and answering from them, with a Spring Boot service, Postgres with pgvector, a local embedding
model, a local language model and an nginx edge, run with Docker Compose.

## Domain map

| Domain | Kind | Responsibility | Spec |
|---|---|---|---|
| ask-service | deployable | Finds passages and answers from them (from v1) | [`domains/ask-service/`](../domains/ask-service/design.md) |
| eval | question set | Builds the document slice; judges each stage from v1 | [`domains/eval/`](../domains/eval/design.md) |
| edge | config only (nginx) | The public URL surface | [`domains/edge/`](../domains/edge/design.md) |
| releases | delivery and measurement | Trains, compose stack, observability, load suite, scripts, CI | [`domains/releases/`](../domains/releases/design.md) |

Repo-wide build files belong to no domain: `pom.xml`, `.mvn/`, `mvnw`, `.sdkmanrc`, `project.env`.

## Master diagram (protocols, no ports)

```mermaid
flowchart LR
  client([client]) -- HTTP --> edge["edge (nginx)"]
  edge -- "HTTP/1.1 keepalive" --> ask["ask-service"]
  ask -- JDBC --> pg[("Postgres + pgvector")]
  ask -- HTTP --> emb["embedder (llama.cpp)"]
  ask -- "HTTP, streamed" --> llm["model (llama.cpp)"]
  subgraph obs["compose profile: observability"]
    prom[Prometheus] --> graf[Grafana]
    pgexp[postgres-exporter]
    cadv[cAdvisor]
  end
  prom -. "HTTP scrape" .-> ask
  prom -. "HTTP scrape" .-> pgexp
  prom -. "HTTP scrape" .-> cadv
  pgexp -. SQL .-> pg
  k6["k6 (load suite)"] -- HTTP --> edge
  k6 -. "Prometheus remote write" .-> prom
```

## Component registry (ports and endpoints live here only)

| Component | Path | Stack | Key deps | Ports / endpoints |
|---|---|---|---|---|
| ask-service 0.0.0 (unreleased) | `services/ask-service/` | Java 25, Spring Boot 4.2 (webmvc, validation, actuator, JDBC, Flyway), Micrometer Prometheus | postgres, embedder, model | 8080 in the compose network; `/actuator/health`, `/actuator/prometheus` |
| embedder | `releases/compose.template.yml` | llama.cpp (digest-pinned), bge-small-en-v1.5 | volume `models`, filled by `embedder-model` | 8080 in the compose network; `/v1/embeddings`, `/health` |
| model | `releases/compose.template.yml`, profile `model`; in the gates `stub-model/nginx.conf` | llama.cpp (digest-pinned), Qwen3.5-2B Q4_K_M | volume `models`, filled by `answer-model` | 8080 in the compose network; `/v1/chat/completions`, `/health` |
| postgres | `releases/compose.template.yml` | PostgreSQL 19, pgvector 1.0 | none | 5432 in the compose network; database `ask_service` |
| edge | `edge/nginx.conf`, copied per train | nginx 1.31 alpine-slim | ask-service | listens 80; published 127.0.0.1:8082 (`project.env:4`) |
| prometheus | `observability/prometheus.yml` | Prometheus 3 | ask-service, postgres-exporter, cadvisor | 127.0.0.1:9092 |
| grafana | `observability/grafana/` | Grafana 13, anonymous viewer | prometheus | 127.0.0.1:3002; dashboards `overview`, `jvm`, `k6`, `postgres` |
| postgres-exporter | `releases/compose.template.yml` | postgres-exporter | postgres | 9187 in the compose network |
| cadvisor | `releases/compose.template.yml` | cAdvisor (digest-pinned) | Docker host | 8080 in the compose network |
| k6 | `load/`, run by `scripts/load.sh` | k6 2.4 in Docker | edge, prometheus | joins the compose network |
