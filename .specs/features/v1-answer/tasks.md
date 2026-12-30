# v1-answer Stage v1, part 2: a streamed answer with its sources — Tasks

## ▶ Resume here

- **Goal:** ask a question through the edge and get a streamed answer with checked sources, or a clear "not in the documents".
- **Before task 1:** `v1-search` is merged.
- **Gates:** S1, E1, G1, G3 of `.specs/steering/spec-rules.md` §7.

Deploy impact: the stack gets a model container and a 1.3 GB download, both only with the profile `model`.

- [ ] 1 **Gate rows and CI.** By hand, outside the factory (guarded paths): the profile `stub` in the gate rows and CI, and the order of events in the design's §5.2. Gate: S1 · after: none — [REQ-ANS-11]
- [ ] 2 **Prompt and citations.** `Prompt`, `Citations`, with property tests. Gate: S1, G1 · after: none — [REQ-ANS-03] [REQ-ANS-04] [REQ-ANS-08]
- [ ] 3 **Slot and queue.** `ModelSlot` with its property test. Gate: S1, G1 · after: none — [REQ-ANS-05]
- [ ] 4 **Model client.** `AnswerModel` adapter with timeouts, closing and error mapping. Gate: S1, G1 · after: none — [REQ-ANS-06] [REQ-ANS-07]
- [ ] 5 **Ask endpoint.** `AskQuestion`, the floor, the event stream, disconnects and failures. Gate: S1, G1 · after: 2, 3, 4 — [REQ-ANS-01] [REQ-ANS-02] [REQ-ANS-05] [REQ-ANS-06] [REQ-ANS-07]
- [ ] 6 **Metrics and logs.** Timers, counters, the log check. Gate: S1, G1 · after: 5 — [REQ-ANS-10]
- [ ] 7 **Containers, edge and smoke test.** Real and stub model, the manifest line, the edge location, the ask round trip. Gate: S1, G1, G3 · after: 1, 5 — [REQ-ANS-09] [REQ-ANS-11]
- [ ] 8 **Gate green.** `python3 .specs/kit/scripts/gates.py` on the integration branch · after: 6, 7 — [REQ-ANS-01]
- [ ] 9 **Spec and README sync.** Domain specs, architecture, README · after: 8 — [REQ-ANS-01] [REQ-ANS-09]
- [ ] 10 **Story PR.** The `### Behaviour`, `### Where to look`, `### Gates` and `### Review` blocks and the `Deploy impact:` line · after: 9 — [REQ-ANS-01] [REQ-ANS-11]
