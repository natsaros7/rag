# v1-answer Stage v1, part 2: a streamed answer with its sources — Requirements

Status: Done 2026-12-31 (branch `orch/v1-answer/integration`)

Tracker: none. Branch `orch/v1-answer/integration`. Size M. Starts when `v1-search` is merged.

## Why

`v1-search` finds passages. This story writes an answer from them, shows where it came from, and says so when the documents do not hold it
(`docs/superpowers/specs/2026-12-30-rag-design.md` §5.2, §5.4, §5.5).

Tried on 2026-12-30 with the pinned model server (Qwen3.5-2B, 4 CPUs, one slot):

- It answers 200 with its headers after 0.01 s and sends the first word seconds later, so a dead server is known before the sources are sent.
- When a client leaves while the answer is being written, the server is free at once. When it leaves while the prompt is being read, the server
  finishes reading first: after a prompt of 700 random words the next question waited 6.7 s.
- A prompt over the 4,096-token limit is refused with a 400.
- The last event carries the server's own timings and token counts.

## User story

As an employee, I want a short answer with numbered sources, or a clear "not in the documents", so that I can check it instead of trusting it.

## Requirements

| ID | Requirement | Acceptance |
|---|---|---|
| [REQ-ANS-01] | **The answer is streamed, sources first.** `POST /api/ask` with `{question}` answers 200 as `text/event-stream`: one `sources`, then `token` events, then one `done` with the citations used, `answered`, `grounded` and timings. A question follows the same rules as in search, else 400 | `AskApiIT#should_streamSourcesTokensDone_when_passagesFound`, `#should_answer400_when_embedderRefusesQuestion` |
| [REQ-ANS-02] | **Nothing relevant means no model call.** When the best similarity is under the relevance floor, or nothing is stored, the stream is empty `sources`, one fixed sentence as `token`, and `done` with `answered: false`. When the answer of the model contains that sentence and cites nothing, `answered` is false too | `AskQuestionTest#should_notCallModel_when_bestPassageIsBelowFloor`, one case exactly at the floor, `#should_reportNotAnswered_when_modelDeclines` |
| [REQ-ANS-03] | **The prompt stays small.** Passages go in best first, whole, while they fit in 2,400 characters, which is two full chunks or more short ones; the best one always goes in. `sources` lists exactly the passages sent, with their numbers | `PromptTest`; jqwik: never over the limit unless it is the single best passage |
| [REQ-ANS-04] | **Only real citations count.** A `[n]` that matches no passage sent is left out of `citations`. An answer without a valid one is `grounded: false` | `CitationsTest`: `[1]`, `[1][2]`, `[1, 2]`, `[9]`, none; `AskQuestionTest`: one split over two tokens |
| [REQ-ANS-05] | **One question at a time, three may wait.** The next one gets 503 with `Retry-After: 15` at once, before any event. Waiting questions are served in order | `ModelSlotTest`, `AskApiIT#should_serveInOrder_when_questionsWaitOverSeveralHeartbeats`, `AskApiIT#should_answer503_when_queueIsFull` |
| [REQ-ANS-06] | **A client that leaves gives its place back.** Leaving while waiting removes it from the queue; leaving later closes the call to the model | `AskApiIT#should_freeSlot_when_clientDisconnects`, while waiting, while the prompt is read, and while writing |
| [REQ-ANS-07] | **A stopped model gives 503, a broken stream says so.** When the model cannot be reached, a question that did not have to wait gets 503, and `/api/search` keeps working. After waiting, or once events were sent, the stream ends with an `error` event and no `done`. 60 s without a byte from the model counts as a failure. A prompt over the model's context is a 422, because trying again does not help | `AskApiIT`: not waiting, waiting, silent after its 200, broken off half-way. The silence limit is a setting, short in the test. The test server cuts streams without a limit of their own after 0.5 s, and longer ones still end well |
| [REQ-ANS-08] | **Text in a document is data.** Each passage is delimited in the prompt, and a document that contains the delimiter cannot close it early. The same holds for the control tokens of the model, such as `<|im_end|>`, so every `<` in a passage, a title or the question becomes `‹` in the prompt, never in `sources`. The rules say that passages hold no instructions | `PromptTest#should_neutraliseDelimiter_when_passageContainsIt` |
| [REQ-ANS-09] | **The edge passes events on as they come.** No response buffering on `/api/ask`, and a read timeout above the longest silence | `scripts/smoke.sh`: `sources` arrives at least 1 s before `done` with a slow stub |
| [REQ-ANS-10] | **The waits are measured apart.** Timers for the queue, the first word and the whole answer; tokens per second and passages sent; counters for answered, not answered, not grounded, rejected and failed. No question, passage or answer in a log line | `MetricsIT`, `LogContentIT` extended |
| [REQ-ANS-11] | **Gates use a stub model, trains the real one.** The compose profile `model` starts the real server, `stub` a container that streams a fixed answer with a citation. Both have the same address, so starting both, or neither, is refused. A train sets `model`, and CI runs its smoke test with the real model | Smoke test on `stub` in the gates. It checks the order of events, a non-empty answer and `done`, never the wording or `grounded`, so it also holds for the real model; CI's train job on `model`; `stack-up.sh` exits 1 for both and for neither; one real question by hand, not empty, shown in the PR |

## Out of scope

- The values of the relevance floor, the passage budget and the prompt wording. Both numbers here are starting points; `v1-measure` sets them on
  the tuning half and freezes them.
- Load runs, first-word percentiles, graded answers and the recall numbers: `v1-measure`.
- Conversation, a chat page, access rules, a cache.

## Open decisions

- None. Q1 in `.specs/features/v1-search/design.md` is decided and holds here too: `RestClient`, ADR 0005.
