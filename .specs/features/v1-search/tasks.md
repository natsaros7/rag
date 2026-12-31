# v1-search Stage v1, part 1: documents in, passages out — Tasks

## ▶ Resume here

- **Goal:** store documents and find passages by meaning, through the edge, with the real embedding model.
- **Before task 1:** the skeleton and the Specter setup are on main, and the maintainer has approved this spec with Q1 (2026-12-31).
- **Gates:** S1, E1, G1, G3 of `.specs/steering/spec-rules.md` §7.

"Critical" marks a task whose pull request needs a human review.

Deploy impact: the stack gets a new container and a model file to download; the Postgres image changes.

- [x] 1 **Decision and design text.** By hand, outside the factory (guarded paths): ADR 0005 after Q1, the design's §5.4, §5.6 and §5.7. Done with this spec. Gate: S1, G1 · after: none — [REQ-SRCH-09]
- [ ] 2 **Models and compose.** By hand: the stack must start on the Mac first. The pgvector image, `embedder`, `embedder-model`, the image in `TestcontainersConfiguration`. Gate: S1, G1, G3 · after: 1 — [REQ-SRCH-11]
- [x] 3 **Domain.** Ids, question, document, `Chunker` with property tests. Gate: S1, G1 · after: none — [REQ-SRCH-04] [REQ-SRCH-06]
- [ ] 4 **Passage index.** Schema, `PassageIndex` adapter, replace, remove and search with their integration tests. Critical: migration. Gate: S1, G1 · after: 2, 3 — [REQ-SRCH-02] [REQ-SRCH-08]
- [ ] 5 **Embedder client.** `Embedder` adapter with timeouts, error mapping, its settings and the stub server for tests. Critical: settings. Gate: S1, G1 · after: 1, 3 — [REQ-SRCH-07] [REQ-SRCH-09]
- [ ] 6 **Document API.** `StoreDocument`, PUT, GET, DELETE, validation, halving, no connection held while embedding, the 50 s limit. Critical: web layer. Gate: S1, G1 · after: 4, 5 — [REQ-SRCH-01] [REQ-SRCH-03] [REQ-SRCH-04] [REQ-SRCH-05] [REQ-SRCH-07] [REQ-SRCH-09] [REQ-SRCH-10]
- [ ] 7 **Search API, metrics, logs.** `SearchPassages`, the endpoint, the timers and the log check. Critical: web layer. Gate: S1, G1 · after: 6 — [REQ-SRCH-08] [REQ-SRCH-09] [REQ-SRCH-14]
- [ ] 8 **Loader.** `eval/load.py` with tests. Critical: `eval/`. Gate: S1, E1 · after: 6 — [REQ-SRCH-13]
- [ ] 9 **Edge and smoke test.** By hand: G3 runs `scripts/smoke.sh`. The search round trip and the text the embedder refuses. Gate: S1, G1, G3 · after: 7 — [REQ-SRCH-04] [REQ-SRCH-07] [REQ-SRCH-12]
- [ ] 10 **Gate green.** `python3 .specs/kit/scripts/gates.py` on the integration branch · after: 8, 9 — [REQ-SRCH-12]
- [ ] 11 **Spec and README sync.** Domain specs, architecture, README · after: 10 — [REQ-SRCH-01] [REQ-SRCH-08]
- [ ] 12 **Story PR.** The `### Behaviour`, `### Where to look`, `### Gates` and `### Review` blocks and the `Deploy impact:` line · after: 11 — [REQ-SRCH-01] [REQ-SRCH-13]
