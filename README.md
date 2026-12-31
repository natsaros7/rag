# rag

A system-design lab: an assistant that answers questions from a company's documents and cites its sources. Everything runs on one machine,
including the language model. Each stage is a release train with a load-test and a question-set result next to it, and records what broke first and why.
It follows [url-shortener](https://github.com/natsaros7/url-shortener), the first system in the series.

**Status:** stage v1 is being built. Documents can be stored, searched by meaning and asked about. Quality and speed are not measured yet.

## Architecture

```mermaid
flowchart LR
    client([client]) -->|":8082"| edge["edge (nginx)"]
    edge --> ask["ask-service<br/>(Spring Boot)"]
    ask --> pg[("Postgres<br/>+ pgvector")]
    ask --> emb["embedder<br/>(llama.cpp, bge-small)"]
    ask --> llm["model<br/>(llama.cpp, Qwen3.5-2B)"]
    subgraph obs["profile: observability"]
        prom[Prometheus] --> graf[Grafana]
        pgexp["postgres-exporter"]
        cadv[cAdvisor]
    end
    prom -.->|scrapes| ask
    prom -.->|scrapes| pgexp
    pgexp -.-> pg
    prom -.->|"container CPU, memory"| cadv
    k6["k6 (load suite)"] -.->|remote write| prom
```

`/internal` and `/actuator` are closed at the edge. Every port is bound to `127.0.0.1`.

## Stages

| Stage | Theme | Result |
|---|---|---|
| v1 | Vector search, with a local model | search and answers work, measurements to come |
| v2 | Keyword plus vector search | planned |
| v3 | Event-driven ingestion, over Kafka | planned |
| v4 | Access rules and personal data | planned |
| v5 | Answer cache | planned |

## Documents

10,000 documents and 500 questions from EnterpriseRAG-Bench (MIT), published as [Document slice 1](https://github.com/natsaros7/rag/releases/tag/rag-slice-1)
and built by [`eval/build_slice.py`](eval/build_slice.py). Scores on this slice must not be compared with the benchmark's leaderboard.

## Run it

Needs Docker. `local` builds the service from the working tree.

```bash
export COMPOSE_PROFILES=model   # or stub: a fixed answer, without the 1.3 GB download
scripts/stack-up.sh local
scripts/smoke.sh
scripts/stack-down.sh        # volumes are kept
```

The first start downloads the models (37 MB and 1.3 GB). Store a document, find it by meaning and ask about it:

```bash
curl -X PUT localhost:8082/api/documents/leave -H 'Content-Type: application/json' \
  -d '{"title": "Parental leave", "text": "New parents get sixteen weeks off with full pay.", "source": "handbook"}'
curl localhost:8082/api/search -H 'Content-Type: application/json' -d '{"question": "How long can I stay home after my baby is born?"}'
curl -N localhost:8082/api/ask -H 'Content-Type: application/json' -d '{"question": "How many weeks of parental leave do new parents get?"}'
```

The answer comes as a stream of events: `sources`, one `token` per piece of text, then `done` with the citations it used. One question is answered
at a time and three may wait; the next one gets a 503.

To load the 10,000 documents, download `documents.jsonl.gz` from [Document slice 1](https://github.com/natsaros7/rag/releases/tag/rag-slice-1).
You can stop the script and start it again; it skips what is stored.

```bash
python3 eval/load.py documents.jsonl.gz
```

With `COMPOSE_PROFILES=model,observability`, `stack-up.sh` also starts Grafana on http://localhost:3002. Ports are in [`project.env`](project.env).

## Build and test

Java 25 comes from [`.sdkmanrc`](.sdkmanrc) (`sdk env install`). Docker must be running for the Testcontainers tests.

```bash
TZ=UTC ./mvnw -B -ntp clean verify
```

## Project structure

```
project.env              name, ports and load limit of this repo
services/ask-service/    the service: Spring Boot, Dockerfile
edge/                    nginx config
stub-model/              stands in for the language model in the gates
releases/                compose template, one folder per train, results
observability/           Prometheus and Grafana provisioning
load/                    k6: lib.js is the harness, main.js the traffic
scripts/                 stack, smoke, load and release scripts
docs/adr/                architecture decisions
docs/load/               load journal and its validity rules
docs/eval/               model measurements
eval/                    builds and loads the document set and its questions
.specs/                  requirements and specs per stage, start at its README
```

## License

[MIT](LICENSE)
