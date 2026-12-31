# RAG POC: design

Date: 2026-12-30 · Status: approved by Nikos, 2026-12-30 · Amended 2026-12-30 with the first measurements ([model fit](../../eval/2026-12-30-model-fit.md)): §5.3, §5.4, §5.6, §6.1, §7, §8, §11, §13 · Amended 2026-12-31 (ADR 0005, model files in a volume): §5.4, §5.6, §5.7, §9, §10, §11 · Owner: Nikos Atsaros

## 1. Intent

An assistant that answers staff questions from a company's own documents, shows its sources, and says so when the documents
do not hold the answer. It is part of a series of public system-design POCs, after the
[URL shortener](https://github.com/natsaros7/url-shortener), and it has the same three equal jobs:

- **Showcase:** a growth story backed by numbers. Here the numbers cover answer quality as well as speed.
- **Learn:** feel what a retrieval system does under load, with stale documents and with access rules.
- **Practice:** every stage answers "what breaks first, and what do you add?".

The scenario behind the design: 8,000 employees, 200,000 documents, about 2,000 questions an hour at peak (0.56 per second),
new documents every day, access by department and role, customer data in some old files, and an audit trail. The POC builds
the same shape at laptop scale. The paper stage (§6) argues the full scale.

## 2. Goals, non-goals, anti-goals

**Goals**
- Ask a question, get a streamed answer with numbered citations to the passages it used.
- Say "the documents do not answer this" instead of guessing.
- Measure retrieval quality with a fixed question set in every stage, next to latency and throughput.
- Never return, cite or cache-serve a passage the asker may not read.
- Keep personal data out of the index, not only out of the answer.
- Run fully offline on a local open-weight model after the first download, at no cost.

**Non-goals**
- A chat UI, multi-turn conversation, agents or tool calling. One question, one answer.
- Training or fine-tuning a model.
- Parsing PDF, Word or scans. Documents arrive as text or Markdown.
- A real identity provider or user management. A script signs development tokens.
- Languages other than English.
- Kubernetes or Helm. The runtime is Docker Compose.

**Anti-goals** (failure even if it works)
- A framework demo where one library call hides retrieval, ranking and filtering.
- "The answers look good" with no question set behind it.
- Access control applied to the answer after the model has already read the passage.
- A number in the README that was not measured, or one that hides its sample size.
- A stack that makes the Mac crawl.

## 3. Constraints

- Public repo `natsaros7/rag`. Base package `org.poc.rag`.
- Java 25, Spring Boot 4.2.x, Maven wrapper: the url-shortener baseline and skeleton.
- The Mac has 24 GiB, shared with other work. All POC containers run in one Colima VM (10 CPU, 18 GiB). §5.6 gives the budget.
- Docker on macOS cannot use the Mac's GPU, so a model in a container runs on the CPU only.
- No paid API. Models and data must have licences that allow a public repo to use them.
- Conventional Commits, scope = component: `contracts`, `ask-service`, `ingest-service`, `edge`, `eval`, `releases`, `build`.

## 4. Approaches considered

### 4.1 Where the search index lives

| Approach | Trade-off | Verdict |
|---|---|---|
| **Postgres with pgvector, plus Postgres full-text search** | One store to run, back up and secure. Vector search, keyword search, the access filter and the version check share one SQL statement and one transaction. Its keyword ranking is weaker than BM25 | **Chosen.** pgvector 1.0 publishes a Postgres 19 image for arm64, the same Postgres major as the shortener |
| OpenSearch | Best keyword ranking, hybrid search built in. A JVM cluster needs 1 to 2 GB more, and becomes a second store to keep in step | Rejected at this scale. The paper stage says when it wins |
| Dedicated vector database (Qdrant, Milvus) | Fastest filtered vector search. Another store, and keyword search and joins still live elsewhere | Rejected: vector search is not expected to be the limit at this size |

### 4.2 Where the model runs

| Approach | Trade-off | Verdict |
|---|---|---|
| **llama.cpp server in a container, CPU only** | Slow, but the same on any machine and in CI, with fixed CPU and memory limits, so stages compare | **Chosen** |
| Model on the Mac itself, using the GPU | Several times faster. Not reproducible from a clone, outside the compose limits, and it competes with the VM for the same memory | Kept as a one-variable switch (`MODEL_BASE_URL`) for demos. Never used for published numbers |
| Hosted API | Best answers. Costs money and sends documents out | Rejected by the free-local-model decision |

### 4.3 How services are cut

| Approach | Trade-off | Verdict |
|---|---|---|
| One service throughout | Simplest. Bulk ingestion and questions then share one process and one release | Right for v1 and v2 only |
| **One service first, ingestion split out at v3** | The split has a measured reason: loading documents slows questions down | **Chosen** |
| Separate retrieval, generation and ingestion services from the start | More network hops. Retrieval and generation always change and scale together here | Rejected: the model server is already its own process |

## 5. Architecture

### 5.1 Final shape (v5)

Dashed box: this system. Solid arrows with numbers: one question. Dashed arrows with letters: a document on its way into the index.

```mermaid
flowchart LR
    user([Employee]):::ext
    src([Document sources]):::ext
    subgraph sys["RAG system"]
        edge["edge<br/>routes, streams, limits size"]
        ask["ask-service<br/>filters, retrieves, answers"]
        ingest["ingest-service<br/>cleans, chunks, embeds"]
        embed["embedder<br/>text to vector"]
        model["model server<br/>writes the answer"]
        kafka{{"Kafka<br/>document-events"}}
        idx[("rag DB<br/>index, cache, audit")]
        docs[("documents DB<br/>originals and clean text")]
    end
    user <-->|"1 question + token<br/>7 streamed answer + citations"| edge
    edge -->|"2 forward"| ask
    ask -->|"3 embed the question"| embed
    ask -->|"4 cache, then search with access filter"| idx
    ask -->|"5 question + allowed passages"| model
    ask -->|"6 audit records"| idx
    src -.->|"a. send a document"| edge
    edge -.->|"b. forward"| ingest
    ingest -.->|"c. original, then clean text"| docs
    ingest -.->|"d. embed chunks"| embed
    ingest -.->|"e. outbox"| kafka
    kafka -.->|"f. replace the document's chunks"| ask
    classDef ext fill:#e5e7eb,stroke:#6b7280,color:#111827
    style sys stroke-dasharray: 6 4,fill:none
```

| Component | From | Owns | Talks to |
|---|---|---|---|
| `edge` | v1 | nginx config only. Public paths, no response buffering on the answer stream, body size limit. `/internal/*` and `/actuator/*` are closed | Services |
| `ask-service` | v1 | The `ask_service` database: chunks, vectors, full-text index, and later the audit log and answer cache. Retrieval, prompt, answer checks | embedder, model server; consumes `document-events` from v3 |
| `ingest-service` | v3 | The `ingest_service` database: originals, clean text, version, processing state. Personal-data removal (v4), chunking, embedding | embedder; publishes `document-events` through a transactional outbox |
| `contracts` | v3 | Protobuf `DocumentIndexed` and `DocumentRemoved`, topic names | Nothing |
| `embedder` | v1 | llama.cpp server with the embedding model | Nothing |
| `model` | v1 | llama.cpp server with the answer model | Nothing |

### 5.2 One question, step by step

```mermaid
sequenceDiagram
    autonumber
    actor U as Employee
    participant A as ask-service
    participant E as embedder
    participant D as rag DB
    participant M as model server
    U->>A: POST /api/ask + token
    A->>A: read groups from the verified token (v4)
    A->>E: embed the question
    E-->>A: vector
    A->>D: cached answer for these groups, sources unchanged? (v5)
    A->>D: vector + keyword search, filtered by groups
    D-->>A: best passages that fit the prompt budget
    alt nothing relevant enough
        A-->>U: "not in the documents"
    else passages found
        A->>A: take a model slot, or 503 + Retry-After when the queue is full
        A->>D: audit: who asked, what is shown (v4)
        A->>M: rules + numbered passages + question
        M-->>A: accepted, or 503 to the employee
        A-->>U: event sources
        loop until done
            M-->>A: token
            A-->>U: event token
        end
        A->>A: check every citation against the passages sent
        A-->>U: event done (citations, grounded, timings)
    end
    A->>D: audit: outcome (v4)
```

### 5.3 One document, step by step (v3 onward)

```mermaid
flowchart LR
    s([Source]):::ext -.->|"a. send"| o[("original<br/>restricted store")]
    o -.->|"b. remove personal data (v4)"| c[("clean text<br/>+ access groups")]
    c -.->|"c. chunk"| ch["chunks<br/>150 to 350 tokens"]
    ch -.->|"d. embed"| v["vectors<br/>384 numbers each"]
    v -.->|"e. DocumentIndexed<br/>(id, version, chunks)"| k{{Kafka}}
    k -.->|"f. newer version?<br/>swap in one transaction"| i[("index")]
    k -.->|"cannot be processed"| dl{{"dead-letter topic"}}
    classDef ext fill:#e5e7eb,stroke:#6b7280,color:#111827
```

- The event carries the whole new state of one document, keyed by document id, with an increasing version. The consumer ignores
  an equal or older version and otherwise replaces all of that document's chunks in one transaction. Duplicates and late
  events are therefore harmless without a table of processed events.
- `DocumentRemoved` leaves a tombstone row with its version, so a late older event cannot bring the document back.
- A document over 200 KB of text is refused with 413, in every stage and before any processing. That keeps an event below Kafka's
  default 1 MB limit. The script that builds the document slice (§5.6) fails if a reference document is over the limit.
- The clean text is kept, so the index can be rebuilt when the chunking or the embedding model changes. A rebuild fills a new index
  generation beside the live one, and ask-service switches when it is complete. Questions keep working throughout.

### 5.4 Domain rules

- **`Question`:** 3 to 1,000 characters after trimming. **`DocumentId`**, **`DocumentVersion`** and **`AccessGroups`**
  (never empty) validate at construction.
- **Chunk:** 150 to 350 tokens, so two to four fit the prompt budget, cut at paragraph or sentence ends, and prefixed with the document title.
  Stage 1 picks the size on the tuning half of the question set. The embedding model reads at most 512 tokens, and the server refuses a longer text, so such a chunk is halved.
- **Prompt budget:** rules, passages and question together stay within about 800 tokens, because reading them is most of the wait for the first
  word. Smaller chunks mean more of them fit. Which mix finds the right document most often is measured, not assumed.
- **Relevance floor:** when the best passage is below it, the answer is "not in the documents" and the model is not called.
  It always compares the raw vector similarity, also after v2, because a fused rank says nothing about how relevant a passage is.
- **Citations:** the prompt numbers the passages. After generation, a citation that matches no passage sent is dropped. An answer
  left with no valid citation is marked `grounded: false`, because a streamed answer cannot be taken back.
- **Passages are data.** Text inside a document that looks like an instruction is delimited in the prompt. The real protection is
  structural: the model has no tools and only sees passages the asker may already read.
- **Queueing:** the model server answers one question at a time, because two at once nearly doubled the wait for 9% more answers. Its own prompt cache is off, because it grows with every question, past what the container can hold. `ask-service` keeps a short bounded queue in front of it and answers
  503 with `Retry-After` when it is full. Waiting without a limit would only move the failure to a timeout.

### 5.5 API

| Method | Path | Service | Result |
|---|---|---|---|
| POST | `/api/ask` `{question}` | ask-service | 200 `text/event-stream`: `sources`, `token`…, `done`; 400 invalid; 401 no valid token (v4); 503 queue full |
| POST | `/api/search` `{question, limit?}` | ask-service | 200 ranked passages without calling the model; used by the question set and load tests |
| PUT | `/api/documents/{id}` `{title, text, source, groups}` | ask-service (v1, v2), ingest-service (v3+) | v1, v2: 200 when searchable. v3+: 202 with the version. 413 over 200 KB |
| GET | `/api/documents/{id}` | same as PUT | 200 version and state; 404 |
| DELETE | `/api/documents/{id}` | same as PUT | 204 (v1, v2), 202 (v3+) |

From v4 every path needs a signed token. Document paths need the `publisher` role.

### 5.6 Models, data and memory

| Role | Choice | Licence | File | Why |
|---|---|---|---|---|
| Answers | Qwen3.5-2B, 4-bit, thinking off | Apache 2.0 | 1.28 GB | Small enough for the shared Mac and for CPU speed |
| Tried and dropped | Granite 4.2 3B, 4-bit, thinking off | Apache 2.0 | 2.24 GB | Reads at less than half of Qwen's speed, and leaves no room for its model file in 3 GB |
| Embeddings | bge-small-en-v1.5, 384 dimensions | MIT | 37 MB (8-bit) | English only, fast on CPU, about 1.5 KB per vector |

The stack downloads each model file once, at a pinned revision into a volume, and checks its SHA-256. They are never committed or baked into an image.

**Documents and questions:** a slice of [EnterpriseRAG-Bench](https://huggingface.co/datasets/onyx-dot-app/EnterpriseRAG-Bench)
(MIT), a synthetic company with 500 questions, reference documents, and questions whose answer is missing on purpose. The full
set has 512,000 documents, too many to embed on a laptop. The questions refer to 722 documents. The slice holds
those, less the 60 withheld on purpose and one with an ambiguous id (§8), plus a fixed random sample up to 10,000. It is published once as a release file with the dataset's licence, citation and its
"never train on this" marker, so a visitor does not download 1.4 GB. Fewer distracting documents make retrieval easier, so
**scores here must not be compared with the public leaderboard**, and the README says so.

| Container | Memory limit | CPU limit | From |
|---|---|---|---|
| model | 3 GB | 4 | v1 |
| embedder | 512 MB | 2 | v1 |
| postgres | 1 GB | 1 | v1 |
| ask-service | 512 MB | 1 | v1 |
| edge | 64 MB | 0.5 | v1 |
| ingest-service | 512 MB | 0.5 | v3 |
| kafka | 1 GB | 0.5 | v3 |
| **Total** | **5.1 GB at v1, 6.6 GB at v3** | **8.5 at v1, 9.5 at v3** | |

Observability adds about 1.1 GB. The model limit covers one slot of 4,096 tokens.
CPU limits stay the same in every stage. With observability and k6 they add up to more than the VM's 10 CPUs, so the shortener's rule applies: a run where the VM has under 15% idle CPU is invalid.

### 5.7 Inside each service

The shortener's hexagonal layout: `domain`, `application` with ports in and out, `adapter/in`, `adapter/out`, `config`.

- Out-ports in ask-service: `PassageIndex`, `Embedder`, `AnswerModel`, and later `AnswerCache` and `AuditLog`.
- The `Embedder` and `AnswerModel` adapters call llama.cpp's OpenAI-compatible API with Spring's `RestClient`, not with Spring AI (ADR 0005).
  Retrieval, filtering and ranking are written here, because retrieval, filtering and ranking are what this POC exists to show.
- SQL goes through `JdbcClient`. No database transaction or connection is held while the model is writing.

## 6. Stages (release trains)

Each stage ends with a train in `releases/`, a load run, and a question-set run. All three go into the README table.

| Train | Stage | Built | Measured | Interview point |
|---|---|---|---|---|
| v1 | Vector search | ask-service: load documents, embed, HNSW index, streamed answer with citations, refusal, bounded queue | recall@5 per question category; HNSW against an exact scan; first-word time; questions per minute before the target breaks; search req/s | A RAG system has two speeds: search takes milliseconds, the model takes seconds. Which one do you scale? |
| v2 | Keyword plus vector | Postgres full-text search beside the vector search, merged by reciprocal rank fusion | recall@5 and MRR per category against v1; added search latency; search p95 while 1,000 documents load | Meaning finds paraphrases, keywords find codes and names. Why merge ranks and not scores? |
| v3 | Event-driven ingestion | ingest-service, contracts, outbox, Kafka, versioned replace, dead-letter topic. Document writes leave ask-service | The same loading run against v2; time from publish to searchable; index exact after forced duplicates and reordering; full rebuild time | Keep slow work off the question path; how fresh is the index? |
| v4 | Access rules and personal data | Signed tokens; groups on every chunk; filter inside the search; restricted documents in their own table; personal data removed before the index; audit log | Forbidden passages returned (must be 0); search recall and latency when the asker may read 50%, 10% and 1% of documents; share of planted personal data caught, and false alarms | Where exactly is the access check, and what does it match against? |
| v5 | Answer cache | Exact match first, then similar questions. Keyed by the asker's groups; every hit is re-checked against document versions | Hit ratio and first-word time against v4; wrong hits at each similarity threshold; questions per minute at the knee | When is a similar question the same question? |
| Paper | Beyond one machine | README section and diagram: 200,000 documents, 0.56 questions per second, GPU or hosted model, when OpenSearch wins, regional data residency, 7-year write-once audit | n/a | "And at 100x?" |

### 6.1 Decisions inside the stages

**v2, ranking.** Vector and keyword search each return their best 50 passages, and fusion adds `1 / (60 + rank)` from each list.
Question words are joined with OR, because natural questions rarely contain only words from the document. Postgres full-text
ranking does not weigh rare words the way BM25 does. If the "constrained" and "basic" categories do not improve, a BM25
extension is the next option, recorded in an ADR with the numbers. A re-ranking model is left out until recall@50 is clearly higher
than recall@5, which is the gap it could close.

**v3, why split.** The v2 loading run gives the reason. If it shows that loading does not slow search, the split is argued on ownership and
release independence instead, and the README says so. The model server is idle in these runs, to leave CPU headroom. v3 has one more
CPU of containers than v2, and the comparison states that.

**v3, who embeds.** ingest-service embeds and puts vectors in the event. If the consumer in ask-service did it, bulk loads would
be back on the question path. Both services must use the same embedding model, so the event and the index carry its
name, and ask-service refuses a mismatch. Both still share the one embedder container. If the v3 run shows
questions waiting behind bulk loads there, a second embedder for ingestion is the fix.

**v4, access.**
- The filter is built on the server from the verified token, never from the request body, and is part of the search SQL. A
  passage the asker may not read never reaches the application, the prompt or the log.
- A group change takes effect with the next token. A change to a document's groups is a new document version.
- Recall here means the share of passages that an exact scan with the same filter would return. It isolates what the filter does to the
  vector index. Test groups that cover a random 50%, 10% and 1% of documents exist only for this run.
- HNSW with a strict filter can return too few results. pgvector 1.0 keeps scanning by default (iterative scans), and the 1%
  case measures what that costs.
- HR and compliance documents sit in a separate table that the normal database role cannot read. ask-service uses a second role for it,
  only when the token allows it. A mistake in the general filter then cannot expose them.
- The dataset has no access rules, so a fixed, documented mapping assigns them: by source (for example, CRM records to
  sales, pull requests to engineering), with a fixed 2% marked HR or compliance.

**v4, personal data.** Email addresses, phone numbers, IBANs and card numbers are found by pattern and checksum in ingest-service and
replaced by typed placeholders before chunking. Fake values are planted at known places, which gives an exact catch rate.
Names are not detected: that needs another model, and the README lists it as a known gap. Originals stay in the `ingest_service`
database, which ask-service has no credentials for.

**v4, audit.** Two rows per question. The first is written before anything is sent: who, groups, question (with the same personal-data
removal) and the passages about to be shown. If it cannot be written, the answer is 503, so nothing is shown without a record. The second
holds the answer, citations and outcome. The database role can insert and read, not update or delete. Rows form a hash chain, written one at a
time, and the latest hash is copied to the service log every hour. Tampering is detectable only against that outside copy. Write-once
storage for 7 years is argued on paper.

**v5, cache.** The cache is a table in the same Postgres. An answer costs seconds, so a lookup of a few milliseconds is
good enough, and Redis would add a store without a visible gain.

- The key covers the normalised question, the asker's exact set of groups, index generation, prompt version and model version. Without
  the groups, someone with wider access would get an answer built from fewer documents. The cost is a lower hit ratio.
- A hit is served only if every document behind the answer is still at the same version. This also covers a removed document
  and changed access groups.
- "Not in the documents" is never cached. New documents can also make an answer outdated, which no version check sees, so entries expire after
  24 hours.
- Similar-question matching is tested on 100 paraphrases and 300 near misses ("limit per file" against "limit per request"). It ships only
  with no wrong hit among the 300, which puts the true rate under 1% with 95% confidence. Otherwise v5 ships exact match only, and
  the numbers say why.

## 7. Targets and load

| What | Target | Note |
|---|---|---|
| Search, p95 | under 100 ms | `/api/search`, includes embedding the question |
| First word of the answer, p90 | under 5 s | CPU only, one question at a time, queue wait not included; a separate metric reports it. The scenario's "a couple of seconds" needs a GPU, which the paper stage covers |
| Error or rejected rate | under 1% | below the knee |

These are targets, not results. The first measurements gave 3.5 to 3.7 s to
the first word and about 12 answers per minute with this setup, from 10 questions. The model is the limit by a wide margin, and reading the
passages takes most of the wait, so prompt size is the main lever.

- **Search profile:** the shortener's k6 suite (load, stress, breakpoint, spike, and soak at milestones) against `/api/search`.
- **Ask profile:** fixed question rates in steps of 5 minutes until a target breaks. These runs handle few questions, so every
  percentile is reported with its sample size, and p99 is not reported at all.
- First-word time comes from a service metric, because k6 only sees the first byte, which is the `sources` event.
- Questions are drawn with uneven popularity from v1 on, so the v5 cache is compared against the same traffic.
- The shortener's validity rules apply. One load run at a time on this Mac, with nothing else running.

Every stage records what broke first and why, and the next stage starts from that finding.

## 8. The question set as a release gate

| Measure | How | When |
|---|---|---|
| recall@5, recall@50, MRR | Reference documents in the results, per category, over the 409 questions that have them in the slice | Every milestone, full slice |
| Refusal | 80 questions with no known answer in the slice, against wrong refusals on the 409 | Every milestone |
| Citations | Share of cited documents that are reference documents | Every milestone |
| Forbidden passages | Questions asked by people who may not read the source; must be 0 | From v4, every build |
| Answer correctness | 50 fixed answers graded against the dataset's list of expected facts | Every milestone |

- **Where 409 and 80 come from.** Of the 500 questions, 20 have no answer by design and 10 are broad questions without a reference document,
  which are left out of these measures. 20 unanswerable questions are too few to tune on, so 60 single-document questions become unanswerable by
  withholding their document. Another document could still hold the answer. The script found no near copy
  of a withheld document, but it cannot see a paraphrase. So stage 1 checks the best five search hits of these 60 questions by hand and relabels
  where needed. One more question is
  left out, because the dataset gives its document's id to two different documents.
- The questions are split once, half for tuning and half held out. The README reports the held-out half.
- **Settings are frozen after v1:** relevance floor, prompt, chunk size and passage count. A later stage that must change one re-scores the
  earlier trains with it, so the difference between two stages is only the stage.
- A 2B model cannot reliably judge its own answers, and the benchmark's own judge is a paid model. At each milestone the 50 answers are
  graded in a Claude Code session instead, with a pinned model and a written rubric. The previous milestone's answers are graded again in the same
  session, so both sides have the same grader. Grades are committed with a reason for each. The running system never calls a paid service.
- A small slice (300 documents, 60 questions) runs with the real embedder and an exact scan on every pull request. It fails when more than
  3 questions that the committed baseline answers from the right document no longer do.

## 9. Quality gates

The shortener's rules carry over: a failing test first, `should_doX_when_Y`, real Postgres and Kafka through Testcontainers, ArchUnit with
its "empty rule fails" probe, 85% line coverage per module, and no check that cannot fail.

| # | Gate | Command |
|---|---|---|
| G1 | Build, unit, integration, architecture, coverage | `TZ=UTC ./mvnw -B -ntp clean verify` |
| G2 | Contracts, from v3 | `buf lint` and `buf breaking` against the last contracts tag |
| G3 | Stack smoke | `scripts/smoke.sh` on the local stack |
| G4 | Observability | `scripts/obs-check.sh` |
| G5 | Retrieval regression | `scripts/eval.sh small`: the small slice of §8 |

G1 and G3 use a stub model server that streams fixed text, so they are quick and repeatable. The train job in CI runs the smoke test
once with the real model before it proposes a train.

Extra ArchUnit rules: only `adapter/out` and `config` use an HTTP client, and only the Postgres adapter uses JDBC.

## 10. Repository, releases and operations

Same as the shortener: monorepo, released contracts only, a version per service through release-please, immutable images, and `releases/<YYYY.MM.N>/`
trains that keep every earlier stage runnable. A train also pins the model files, the prompt version and the document slice, because
each of them changes the results.

```
rag/
  contracts/                 from v3
  services/ask-service/
  services/ingest-service/   from v3
  edge/                      nginx config
  eval/                      question split, expected baselines, grades, small slice
  load/                      k6 scripts
  releases/  observability/  scripts/  docs/adr/  docs/load/  docs/eval/
```

- Metrics per question: time in queue, embedding, search, first word, tokens per second, passages sent, refusals, cache result.
- Logs never contain question text, passages or answers. They carry the trace id and document ids.
- Readiness covers the database. A model server outage fails `/api/ask` with 503 while `/api/search` keeps working.

**Decision records to write**

| Stage | Records |
|---|---|
| v1 | Monorepo with release trains · Local model in a container on CPU · Postgres for vectors and text · Spring's HTTP client for the model servers · The question set as release gate |
| v2 | Rank fusion with Postgres full-text search |
| v3 | Embedding in ingest-service, whole-document versioned events |
| v4 | Access filter inside the search, restricted table · Personal data removed before the index |
| v5 | Answer cache in Postgres, keyed by groups |

## 11. How it gets built

- Specter 0.18.0 is installed after the repo is scaffolded from the shared skeleton. Each stage is one feature spec, approved before its code.
- The limit is 10 USD of factory cost per story.
- The model measurement came first. It set the single slot, the prompt budget and the memory settings above. The numbers are provisional, and
  the stage 1 load run confirms or replaces them.
- Loading all 10,000 documents is estimated at 40 minutes of embedding, so the load and question-set runs reuse one loaded database volume.

## 12. Calls made in this design (confirmed with the approval)

1. Published numbers come from the CPU-only model in a container. The GPU path is a switch for demos.
2. The documents are a 10,000-document slice of EnterpriseRAG-Bench, republished as a release file in this repo.
3. Answer correctness is graded at milestones by Claude Code on 50 fixed answers. The app itself stays free and local.
4. No Redis: the v5 cache lives in Postgres.
5. Similar-question caching ships only with no wrong hit among 300 near misses.
6. Development tokens come from a script. There is no identity provider in the stack.

## 13. Left to the builder

- HNSW parameters, database pool sizes and queue length (starting at 3, about 15 seconds of waiting).
- Prompt wording, and the exact sentence and paragraph splitter.
- Kafka partitions (starting at 3, keyed by document id), retry times and outbox polling interval.
- The tool behind the stub model server.
- Exact k6 rates and steps, within §7.
