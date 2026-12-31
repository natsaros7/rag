# v1-answer Stage v1, part 2: a streamed answer with its sources — Design

Risk: medium. A slot that is not given back stops all answers without an error, so the queue and the disconnect handling get the deep review.
Decided in `docs/adr/0003-local-model-in-a-cpu-container.md` and `docs/adr/0005-rest-client-for-the-model-servers.md`.

- **Touches:** `services/ask-service/` `edge/nginx.conf` `releases/compose.template.yml` `scripts/smoke.sh` `scripts/stack-up.sh` `scripts/cut-train.sh`
  `scripts/load.sh` `README.md` `docs/load/README.md` `stub-model/` `.github/workflows/ci.yml` `CLAUDE.md` `.specs/steering/spec-rules.md` `docs/superpowers/specs/2026-12-30-rag-design.md`

## Approach

### ask-service ([REQ-ANS-01] [REQ-ANS-02] [REQ-ANS-03] [REQ-ANS-04] [REQ-ANS-05] [REQ-ANS-06] [REQ-ANS-07] [REQ-ANS-08] [REQ-ANS-10])

| Where | What |
|---|---|
| `domain/Prompt` | Pure function from question and passages to the rules, the numbered passages that fit, and the question. Replaces the delimiter inside passages [REQ-ANS-03] [REQ-ANS-08] |
| `domain/Citations` | Reads `[n]` from the finished answer and keeps the valid ones [REQ-ANS-04] |
| `application/AskQuestion` | Search, floor, slot, model, citations. Reports to an `AnswerListener` with `sources`, `token`, `done`, `failed` [REQ-ANS-01] [REQ-ANS-02] |
| `application/ModelSlot` | One permit and a first-in, first-out queue of at most three. `tryEnter` never blocks and says at once whether the queue is full; the ticket it gives is then awaited once, not in a polling loop, which would send a waiting question to the back [REQ-ANS-05] |
| `application/port/out/AnswerModel` | Starts one answer and hands out its tokens one by one; closing it closes the connection. Throws `ModelUnavailableException` |
| `adapter/out/model/` | `POST /v1/chat/completions` with `stream: true`, `temperature: 0`, 150 tokens at most and `chat_template_kwargs: {"enable_thinking": false}`, the form used in the measurement. Connect 1 s. The 60 s limit is a socket read timeout, so it measures silence on every read. That needs `SimpleClientHttpRequestFactory`: the JDK HTTP client, which Spring Boot picks by default, has no limit per read |
| `adapter/in/web/AskController` | Runs search and `tryEnter` before it returns the `SseEmitter`, because after that the status is fixed. It is `new SseEmitter(0L)`: without the 0, Tomcat's default cuts the stream at 30 s. Each question gets a virtual thread, which waits, reads the model and writes. When the client leaves, that thread is interrupted. On a virtual thread this ends a blocked socket read too, so one signal covers the queue, the prompt and the answer [REQ-ANS-06] |
| `config/` | `ask.relevance-floor` 0.6, `ask.context-chars` 2,400, `ask.queue` 3, `model.base-url` (`MODEL_BASE_URL`) |

The order matters: search, then a place in the queue. A question that gets the slot at once also waits for the model's 200 before the response starts,
so its failures are still a plain 503. A question that has to wait is committed to status 200 when its waiting starts.

A separate timer sends a comment line every 5 s until the first word. Without a write, a client that left is not noticed, neither while waiting nor
while the model reads the prompt. The model server finishes reading a prompt even when nobody listens, so the next question can still wait a few seconds more.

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
| `releases/compose.template.yml` | `model` (profile `model`): the llama.cpp image by digest, 4 CPUs, 3 GB, `-np 1 -c 4096 --cache-ram 0`, with a one-time download container like the embedder's. The file is Qwen3.5-2B Q4_K_M from `unsloth/Qwen3.5-2B-GGUF` at `f6d5376` (Apache 2.0, 1.28 GB). `stub-model` (profile `stub`): nginx with the network alias `model`; `cut-train.sh` leaves it out of a train. ask-service does not depend on either to start |
| `stub-model/nginx.conf` | Answers the chat path with a fixed event stream, sent slowly with `limit_rate` |
| `scripts/stack-up.sh`, `scripts/cut-train.sh` | Refuse `model` together with `stub`, and a start with neither, so `COMPOSE_PROFILES=observability` alone cannot drop the model from a load run; `train.env` gets `COMPOSE_PROFILES=model`, and `stub-model/` is not part of a train |
| `edge/nginx.conf` | A location for `/api/ask`: `proxy_buffering off`, `proxy_read_timeout 75s` |
| `CLAUDE.md`, `ci.yml`, spec-rules §7 | The stack rows and the CI `stack` job set `stub`, the observability row `observability,stub`; the CI `train` job keeps the train's own `model` |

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
- **Slot:** jqwik over random orders of finish, failure and leaving; the permit always comes back and nobody overtakes. Leaving the queue by interrupt gives the place back.
- **Integration:** the stub server of `v1-search`, extended to stream, stall, break off and refuse.
- **By hand:** three questions of the small slice on the real model, one of them without an answer.

## Rollout / rollback

Together with `v1-search` and `v1-measure` this becomes the first train. Rollback is the previous commit; nothing is stored.

## Spec and doc impact

- `.specs/domains/ask-service/`, `edge/`, `releases/` and `.specs/system/`: the question flow and the two model containers.
- `docs/superpowers/specs/2026-12-30-rag-design.md` §5.2: the order of `sources` and the model call.
- `README.md`: diagram, how to ask a question, the 1.3 GB download.
