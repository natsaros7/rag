# v1-search Stage v1, part 1: documents in, passages out — Design

Risk: medium. It creates the schema every later stage builds on. Decided in `docs/adr/0003-local-model-in-a-cpu-container.md`,
`docs/adr/0004-postgres-for-vectors-and-text.md` and `docs/adr/0005-rest-client-for-the-model-servers.md`.

- **Touches:** `services/ask-service/` `edge/nginx.conf` `releases/compose.template.yml` `scripts/smoke.sh` `eval/load.py` `eval/test_load.py`
  `docs/adr/` `docs/superpowers/specs/2026-12-30-rag-design.md`

## Approach

### ask-service ([REQ-SRCH-01] [REQ-SRCH-02] [REQ-SRCH-03] [REQ-SRCH-04] [REQ-SRCH-05] [REQ-SRCH-06] [REQ-SRCH-07] [REQ-SRCH-08] [REQ-SRCH-09] [REQ-SRCH-10] [REQ-SRCH-14])

Base package `org.poc.rag.ask`.

| Where | What |
|---|---|
| `domain/DocumentId`, `domain/Question`, `domain/Document` | Records that validate at construction [REQ-SRCH-04] [REQ-SRCH-08] |
| `domain/Chunk`, `domain/Chunker` | Pure function from text to chunks, and `Chunk.halves()`, which keeps the same promises [REQ-SRCH-06] [REQ-SRCH-07] |
| `domain/Passage` | Record: document id, title, source, position, text, similarity |
| `application/StoreDocument` | Chunk, embed in batches of 16, then replace in one transaction. On `TextTooLongException` it tries the batch one by one and halves only what is refused; positions are numbered after that. The whole PUT has 50 s, below the edge's 60 s [REQ-SRCH-01] [REQ-SRCH-07] [REQ-SRCH-10] |
| `application/SearchPassages` | Embed the question, then search. Used again by `v1-answer` [REQ-SRCH-08] |
| `application/port/out/Embedder` | `List<float[]> embed(List<String>)`. Throws `TextTooLongException` or `EmbedderUnavailableException` |
| `application/port/out/PassageIndex` | `long replace(Document, List<EmbeddedChunk>)`, `find`, `remove`, `search(float[], int)` |
| `adapter/out/embedder/` | Client for `POST /v1/embeddings`. Connect 1 s; read 5 s for a question, 30 s for a batch. A 400 whose message holds "too large to process" becomes `TextTooLongException`, any other failure, an unknown host included, `EmbedderUnavailableException` [REQ-SRCH-07] [REQ-SRCH-09] |
| `adapter/out/postgres/` | `JdbcClient`; the only package that names the tables. `replace` upserts the document row first, so its row lock orders two writers, then deletes and inserts chunks [REQ-SRCH-02] |
| `adapter/in/web/` | Controllers and ProblemDetail mapping; a question the embedder refuses for length is 400. The PUT record has a `groups` component; any value but null is 400, and null means no groups. Other unknown fields are ignored, as Spring Boot does by default, which the answers of the model servers need too [REQ-SRCH-05] |
| `config/` | `@ConfigurationProperties`: base URL, timeouts and the 50 s limit of a PUT, all short in tests. Tests set values with `@DynamicPropertySource`, next to the test that needs them |
| Failure limits | "200 KB" is 200,000 bytes, the limit the slice was built with |
| Metrics | Timers `rag.embed` and `rag.db`, which Prometheus shows as `rag_embed_seconds` and `rag_db_seconds`, tagged `operation=search` or `store` [REQ-SRCH-14] |

Schema, `V1__documents.sql`:

| Table | Columns |
|---|---|
| `document` | `id text` primary key, `version bigint`, `title text`, `source text`, `updated_at timestamptz` |
| `chunk` | `document_id` (cascade on delete), `position int`, `text text`, `embedding vector(384)`; primary key both; HNSW index with cosine distance, default parameters |

Every connection sets `hnsw.iterative_scan = strict_order`, so passages come back in true order and a large limit is filled. pgvector 1.0 scans on by
default; naming the mode keeps the result independent of a default. `hnsw.ef_search` is 100 and is tuned in `v1-measure` [REQ-SRCH-08].

```mermaid
sequenceDiagram
  participant C as client
  participant A as ask-service
  participant E as embedder
  participant D as Postgres
  C->>A: PUT /api/documents/{id}
  A->>A: validate, cut into chunks
  loop batches of 16
    A->>E: title + chunk
    E-->>A: vectors
  end
  A->>D: one transaction: document row, old chunks out, new chunks in
  A-->>C: 200 with the version
  C->>A: POST /api/search
  A->>E: question
  E-->>A: vector
  A->>D: nearest chunks
  A-->>C: passages, best first
```

### Stack and scripts ([REQ-SRCH-04] [REQ-SRCH-07] [REQ-SRCH-11] [REQ-SRCH-12] [REQ-SRCH-13])

| Where | What |
|---|---|
| `releases/compose.template.yml` | Postgres image becomes `pgvector/pgvector:1.0.0-pg19`, same Postgres major. New `embedder`: 2 CPUs, 512 MB, no published port, health check on `/health`, the image and arguments of `docs/eval/2026-12-30-model-fit.md`: `--embedding -t 2 -c 2048 -b 512 -ub 512 -np 4` |
| `embedder-model`, in the same file | Runs once before `embedder`: downloads to a temporary name into the volume `models`, checks the SHA-256, then renames it to its checksum. A file that fails the check is fetched again once. Tried on 2026-12-30: `docker compose up --wait` accepts a run-once container that ended with 0, also on a second start, and fails on 1. The file is `bge-small-en-v1.5-q8_0.gguf` from `CompendiumLabs/bge-small-en-v1.5-gguf` at `d32f8c0` (MIT, 37 MB) |
| `edge/nginx.conf` | A comment only: nginx's default limit of 1 MB leaves room for 200 KB of text, and its own 413 is an HTML page |
| `eval/load.py` | Standard library only. Reads `documents.jsonl.gz`, or only what `small.json` lists, with a few workers, and skips documents already stored. One of the 10,000 documents holds NUL characters, which the service refuses; the loader sends U+FFFD instead |

## Trade-offs

**Considered:**

| Option | Gains | Costs | Ops impact (monitoring, debugging, rollback) | Why not |
|---|---|---|---|---|
| **Character-limited chunks, halved when refused** | Pure domain code, no extra call. Measured on the whole slice | Token counts vary; 20 of 50,663 chunks need the split | A counter shows splits | — |
| Do nothing | None | No search, no stage | None | The stage exists to be measured |
| Count tokens with the embedder's `/tokenize` | Exact sizes | One more call per document, and chunking depends on a running server | One more way to fail | The error is 0.04% of chunks and is handled |
| A script that downloads models into the repo folder | Files are easy to find | Every train, CI and the factory need the path and a cache | One more step before the first start | A volume filled by the stack works the same everywhere, and a train pins the file by copying the compose file |
| Queue the PUT and answer 202 | Short requests | Needs a worker and a state to poll | More to watch | That is stage v3, and v1's slow loading is the reason for it |
| IVFFlat index | Smaller, faster to build | Needs data before it is built, loses recall as data changes | Rebuilds to schedule | Documents arrive one by one here |

**Fit:** first half of stage v1 · verdict: must.

**Reversibility and future look:** the API and the ports stay when v3 moves writing to ingest-service. Changing the embedding model or the chunk size means
loading everything again, about 40 minutes for the slice. The guard is the ArchUnit rule that only `adapter/out/postgres` uses JDBC.

## Decisions

### Q1 How does ask-service call the two model servers?
The design says Spring AI 2.1, only inside the two adapters. Tried on 2026-12-30: `spring-ai-openai` 2.1.1 fails this repo's dependency check, because it
brings two versions of a JSON schema library. It also adds the OpenAI SDK, OkHttp, the Kotlin runtime and a second Jackson. The app makes two HTTP calls.
- a: Spring's own `RestClient` — two small adapters and a streaming reader of our own, no new dependency; Spring AI is not shown in this repo
- b: Spring AI — a familiar name in the Java world and a ready streaming client; needs version overrides that must be kept up to date
- recommended: a
- decided: a 2026-12-31 maintainer (chat)

## Tests

- **Unit:** `Chunker` with no line breaks, only line breaks, one giant word, emoji at the cut; jqwik properties of [REQ-SRCH-06].
- **Integration:** the pgvector image through Testcontainers, declared as a substitute for `postgres`; a stub embedder on the JDK's `HttpServer` with fixed vectors, which can refuse, hang or be down.
- **Stack:** the smoke test uses the real embedder, because it is small (37 MB, about 110 MB of memory).

## Rollout / rollback

Nothing is released yet, so there is no old data. Rollback is the previous commit and an empty volume.

## Spec and doc impact

- `.specs/domains/ask-service/`, `edge/`, `releases/`, `eval/` and `.specs/system/`: filled by the sync task.
- `docs/superpowers/specs/2026-12-30-rag-design.md` §5.4: the embedder refuses a long chunk, it does not cut it. §5.6: model files live in a volume. §5.7, §9 and §11: `RestClient` instead of Spring AI. Done with task 1.
- `README.md`: diagram, how to load documents and search.
