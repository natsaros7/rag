# 0004. Postgres for vectors, text and keyword search

- Status: Accepted
- Date: 2026-12-30

## Context

Search needs an index over vectors, from v2 also over words, and from v4 an access rule on every passage. The slice has 10,000 documents and about 50,000
chunks. The design is `docs/superpowers/specs/2026-12-30-rag-design.md` (§4.1).

## Options

| Option | Why it lost or won |
|---|---|
| OpenSearch | Best keyword ranking, and mixed search is built in. Needs 1 to 2 GB more memory and is a second store to keep in step. Rejected at this size. |
| A dedicated vector database | Fastest filtered vector search. Another store, while keywords and joins still live elsewhere. Rejected: vector search is not expected to be the limit here. |
| Postgres with pgvector and its full-text search | One store to run, back up and secure. Vectors, words, the access rule and the version check share one statement and one transaction. Its keyword ranking is weaker than BM25. Chosen. |

## Decision

- One database per service. A chunk row holds its text and its vector, and is deleted with its document.
- An HNSW index with cosine distance. The scan mode is set to strict order on every connection, so results come back in true order and a large result is filled.
- Only the database adapter names these tables.

## Consequences

- A document changes in one transaction, so a search never sees half of it.
- The image is `pgvector/pgvector`, not the official Postgres image, and its major version has to follow the rest of the series.
- If keyword quality is too low in v2, a BM25 extension is the next option, with the numbers in a new decision.
