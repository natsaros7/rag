# v1-answer Stage v1, part 2: a streamed answer with its sources — Design

Risk: medium. A slot that is not given back stops all answers without an error, so the queue and the disconnect handling get the deep review.
Decided in `docs/adr/0003-local-model-in-a-cpu-container.md`.

- **Touches:** `services/ask-service/` `edge/nginx.conf` `releases/compose.template.yml` `scripts/` `stub-model/` `models/manifest.txt`
  `observability/` `.github/workflows/ci.yml`

## Approach

### ask-service ([REQ-ANS-01] [REQ-ANS-02] [REQ-ANS-03] [REQ-ANS-04] [REQ-ANS-05] [REQ-ANS-06] [REQ-ANS-07] [REQ-ANS-08] [REQ-ANS-10])

| Where | What |
|---|---|
| `domain/Prompt` | Pure function from question and passages to the rules, the numbered passages that fit, and the question. Replaces the delimiter inside passages [REQ-ANS-03] [REQ-ANS-08] |
| `domain/Citations` | Reads `[n]` from the finished answer and keeps the valid ones [REQ-ANS-04] |
| `application/AskQuestion` | Search, floor, slot, model, citations. Reports to an `AnswerListener` with `sources`, `token`, `done`, `failed` [REQ-ANS-01] [REQ-ANS-02] |
| `application/ModelSlot` | A fair semaphore with one permit and a count of waiting callers, both from configuration [REQ-ANS-05] |
| `application/port/out/AnswerModel` | Starts one answer and hands out its tokens one by one; closing it closes the connection. Throws `ModelUnavailableException` |
| `adapter/out/model/` | `POST /v1/chat/completions` with `stream: true`, `temperature: 0`, 150 tokens at most and thinking off. Connect 1 s, at most 60 s without data |
| `adapter/in/web/AskController` | `SseEmitter` on a virtual thread. A failed write or a closed connection interrupts the work [REQ-ANS-06] |
| `config/` | `ask.relevance-floor` 0.6, `ask.context-chars` 2,400, `ask.queue` 3, model base URL |

The order matters: search first, then the slot, then the model's 200, and only then the `sources` event. Until that point every failure is still a
plain 503. A comment line is sent every 5 s while a client waits, because without a write a closed connection is not noticed.
That comment is the first write, so a question that has to wait is committed to 200 and a later failure becomes an `error` event.

```mermaid
stateDiagram-v2
  [*] --> Searching: question accepted
  Searching --> NotInDocuments: best passage under the floor
  Searching --> Waiting: passages found
  Searching --> Refused: queue full, 503
  Waiting --> Reading: slot free
  Waiting --> Gone: client left
  Reading --> Writing: first word
  Reading --> Failed: model error
  Reading --> Gone: client left
  Writing --> Done: citations checked
  Writing --> Failed: model error
  Writing --> Gone: client left
  Done --> [*]: slot given back
  Failed --> [*]: slot given back
  Gone --> [*]: slot given back
  NotInDocuments --> [*]
  Refused --> [*]
```

### Stack ([REQ-ANS-09] [REQ-ANS-11])

| Where | What |
|---|---|
| `releases/compose.template.yml` | `model` (profile `model`): the llama.cpp image by digest, 4 CPUs, 3 GB, `-np 1 -c 4096 --cache-ram 0`. `stub-model` (profile `stub`): nginx with the network alias `model`. ask-service does not depend on either to start |
| `stub-model/nginx.conf` | Answers the chat path with a fixed event stream, sent slowly with `limit_rate` |
| `models/manifest.txt` | Adds Qwen3.5-2B Q4_K_M from `unsloth/Qwen3.5-2B-GGUF` at `f6d5376` (Apache 2.0, 1.28 GB) |
| `edge/nginx.conf` | A location for `/api/ask`: `proxy_buffering off`, `proxy_read_timeout 75s` |
| `CLAUDE.md`, `ci.yml`, spec-rules §7 | The gate rows set the profile `stub` |

## Trade-offs

**Considered:**

| Option | Gains | Costs | Ops impact (monitoring, debugging, rollback) | Why not |
|---|---|---|---|---|
| **One slot and a queue of three in the service** | The wait is bounded and visible, and refusing is cheap | A burst of five gets a 503 | Queue time and rejections are metrics | — |
| Do nothing | None | Search only | None | The stage is about the slow half |
| Let the model server queue | No code | It queues without limit, so everyone times out | The wait hides inside the model's time | Moves the failure |
| Send `sources` before asking the model | The user sees something about 10 ms sooner | A dead model could no longer be a 503 | Errors hide in streams with status 200 | 10 ms is not worth it |
| Check the citations before sending anything | Never shows an ungrounded answer | The user waits for the whole answer | None | `grounded: false` tells the client instead |
| A second model call that judges the answer | Finds wrong claims | Doubles the load on the scarce part, and a 2B model judges badly | A second thing to tune | Graded at milestones instead |

**Fit:** second half of stage v1 · verdict: must.

**Reversibility and future look:** two-way door. The event names are the public contract, and v4 and v5 add to it without changing them.
The cache of v5 goes in front of `ModelSlot`. The fitness function is `ModelSlotTest`: after any mix of finishing, failing and leaving, the permit is back.

## Tests

- **Unit:** a passage of exactly the budget; the floor itself; a citation split over tokens; numbers in the text that are not citations, such as `[2024]`.
- **Slot:** jqwik over random orders of finish, failure and leaving; the permit always comes back and nobody overtakes.
- **Integration:** the stub server of `v1-search`, extended to stream, stall, break off and refuse.
- **By hand:** three questions of the small slice on the real model, one of them without an answer.

## Rollout / rollback

Together with `v1-search` and `v1-measure` this becomes the first train. Rollback is the previous commit; nothing is stored.

## Spec and doc impact

- `.specs/domains/ask-service/`, `edge/`, `releases/` and `.specs/system/`: the question flow and the two model containers.
- `docs/superpowers/specs/2026-12-30-rag-design.md` §5.2: the order of `sources` and the model call.
- `README.md`: diagram, how to ask a question, the 1.3 GB download.
