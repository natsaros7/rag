# rag — Data Flows and Drift Register

Grounded on `f7141d4`, 2026-12-30.

## 1. A request through the edge

How storing and searching go on from there: `.specs/features/v1-search/design.md`. Evidence: `edge/nginx.conf:20-39`, `scripts/smoke.sh:9-62`.

```mermaid
sequenceDiagram
  participant C as client
  participant E as edge (nginx)
  participant L as ask-service
  C->>E: GET /path
  alt first path segment is internal or actuator
    E-->>C: 404 (not proxied)
  else any other path
    E->>L: proxy (keepalive)
    L-->>E: the answer, or a ProblemDetail
    E-->>C: the same
  end
```

## 1b. A question and its answer

Evidence: `services/ask-service/src/main/java/org/poc/rag/ask/application/AskQuestion.java`, `services/ask-service/src/main/java/org/poc/rag/ask/adapter/in/web/AskController.java`.

```mermaid
sequenceDiagram
  participant C as client
  participant A as ask-service
  participant S as search (embedder, Postgres)
  participant M as model
  C->>A: POST /api/ask
  A->>S: question
  S-->>A: passages
  alt none is relevant enough
    A-->>C: sources (empty), the fixed sentence, done
  else three already wait
    A-->>C: 503, Retry-After
  else
    A->>M: rules, passages, question (after waiting for its turn)
    M-->>A: accepted
    A-->>C: sources
    loop every word
      M-->>A: token
      A-->>C: token
    end
    A-->>C: done with checked citations
  end
```

## 2. Release

Every step is run by an admin; workflows only build (ADR 0002). Evidence: `scripts/release.sh:3-5`, `.github/workflows/release.yml`.

```mermaid
sequenceDiagram
  participant N as maintainer
  participant S as scripts/release.sh
  participant GH as GitHub
  participant W as release.yml
  participant R as GHCR
  N->>S: pr
  S->>GH: version pull request (release-please)
  N->>GH: merge
  N->>S: tag
  S->>GH: tag and GitHub release per service
  GH->>W: tag pushed
  W->>R: image, refused if the version exists
  N->>S: train
  S->>GH: train pull request, images pinned by digest
  GH->>GH: CI starts that train and smoke-tests it
```

## Drift Register

Where docs, code and the people you asked disagree. Severity: 🔴 material (fix or decide) · 🟡 doc staleness · 🟢 informational.
Resolved rows stay, marked **RESOLVED YYYY-MM-DD**.

| # | Sev | Drift | Ground truth | Source to fix | Logged |
|---|---|---|---|---|---|
| D1 | 🟡 | Hazard: a train pins the service images by digest, but its nginx and Postgres are mutable tags, so an old stage is not fully frozen | `releases/compose.template.yml:6`, `releases/compose.template.yml:132`, `scripts/cut-train.sh` | Pin both by digest when the first train is cut, or accept it in ADR 0001 | 2026-12-30 |
| D2 | 🟡 | Hazard: the smoke test reads no stage, so a later version of it can fail an older train | `scripts/smoke.sh:1-63`, `scripts/stack-up.sh` | The v2 stage spec | 2026-12-30 |
