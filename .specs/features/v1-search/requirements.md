# v1-search Stage v1, part 1: documents in, passages out — Requirements

Status: Done 2026-12-31 (branch `orch/v1-search/integration`)

Tracker: none. Branch `orch/v1-search/integration`. Size M.

## Why

Verified on `build/specter` 2026-12-30 (`c6df0c3`): ask-service has no use case (`.specs/domains/ask-service/requirements.md`), and its database
has no table. The approved design is `docs/superpowers/specs/2026-12-30-rag-design.md` (§5, §6). Stage v1 is split in three stories, each with
something to show: this one finds passages, `v1-answer` writes answers from them, and `v1-measure` tunes and measures both.

Tried on 2026-12-30 with the pinned embedder and all 10,000 documents of `rag-slice-1`:

- Chunks of at most 1,200 characters plus a title of at most 120 make 50,663 chunks: 299 tokens in the middle, 381 at p95. That is inside the
  design's 150 to 350 for most chunks, without asking a tokenizer.
- 20 of those chunks are over the model's 512 tokens. The embedder refuses the whole request with a 400 ("input (514 tokens) is too large to process").
  It does not cut the text silently, as design §5.4 said before this spec, and it does not say which text of a batch was too long.
- Titles run up to 6,344 characters, so an uncapped title prefix would fill a chunk on its own.
- `pgvector/pgvector:1.0.0-pg19` exists for arm64 and amd64.

## User story

As an employee, I want the passages that match my question by meaning, so that I find a document without knowing its words.

## Requirements

| ID | Requirement | Acceptance |
|---|---|---|
| [REQ-SRCH-01] | **A stored document is searchable at once.** `PUT /api/documents/{id}` with `{title, text, source}` answers 200 with the id and version after its chunks are committed | `DocumentApiIT#should_findPassage_when_documentWasPut`, checked through the `PassageIndex` port |
| [REQ-SRCH-02] | **A new version replaces the old one whole.** A second PUT raises the version by one, and no chunk of the old text stays. A search running meanwhile sees either the old or the new document. Of two PUTs at once, the last to commit wins whole | `PassageIndexIT#should_leaveOnlyNewChunks_when_documentIsReplaced`, `#should_keepOldDocument_when_lastChunkFails`, `#should_keepOneWholeVersion_when_putConcurrently` |
| [REQ-SRCH-03] | **Documents can be read and removed.** GET answers 200 with version, title, source and chunk count, or 404. DELETE answers 204 and removes the chunks, also when the document does not exist | `DocumentApiIT#should_notFindPassage_when_documentWasDeleted`, checked through the `PassageIndex` port, `#should_answer204_when_deletingUnknownDocument` |
| [REQ-SRCH-04] | **Bad documents are refused before any work.** Text over 200 KB of UTF-8 is 413. A title of 0 or over 10,000 characters, an empty text, a source of 0 or over 100, or an id outside `[A-Za-z0-9_-]{1,100}`, and text that Postgres cannot store (a NUL character, half a surrogate pair), is 400 | `DocumentControllerTest` and `DocumentTest`, one case each and both sides of the size limit; no call reaches the embedder |
| [REQ-SRCH-05] | **Access groups are refused, not ignored.** A PUT with a `groups` value other than null is 400 until v4 enforces it, because storing it quietly would publish a restricted document to everyone | `DocumentControllerTest#should_answer400_when_groupsAreSent` |
| [REQ-SRCH-06] | **Chunks end at natural places.** At most 1,200 characters, cut at a paragraph, else a line, else a sentence, else the limit, never inside a surrogate pair. A break in the second half of the chunk wins over an earlier one, so chunks do not get tiny. Joined again they give the original text. The first 120 characters of the title go in front of each for the embedding | `ChunkerTest`; jqwik over random text: no text lost, no chunk empty or over the limit, and the same for the halves of [REQ-SRCH-07] |
| [REQ-SRCH-07] | **A chunk too long for the embedder is halved, not lost.** When the embedder refuses a batch for length, its chunks are tried one by one, and a refused one is halved until it fits. Below 50 characters the PUT is 422 | `StoreDocumentTest#should_splitOnlyLongChunk_when_batchIsRefused`, `#should_answer422_when_smallestPieceIsRefused`; `scripts/smoke.sh` stores a text of digits and symbols that the real embedder refuses at first |
| [REQ-SRCH-08] | **Search ranks by meaning.** `POST /api/search` with `{question, limit?}` answers 200 with passages, best first: document id, title, source, position, text and similarity. The limit is 1 to 50, 5 by default. A question has 3 to 1,000 characters after trimming, else 400. One the embedder refuses for length is 400 too: 600 question marks are about 600 tokens | `PassageIndexIT` with sequential scans off, so the vector index answers: `#should_useVectorIndex_when_searching` reads the plan, `#should_returnExactOrder_when_searching`, `#should_return50_when_limitIs50`; `SearchApiIT#should_answer400_when_embedderRefusesQuestion` |
| [REQ-SRCH-09] | **A stopped embedder gives 503 and changes nothing.** Search answers 503 as ProblemDetail within 6 s. A database that does not answer gives 503 too: after 3 s without a connection, 5 s in a statement or a whole write, or 15 s of silence. A PUT does within 50 s, also when the embedder is only slow; the stored version stays. GET, DELETE and readiness keep working | `EmbedderDownIT`: refused, unknown host, hanging, and slow over several batches; `DocumentControllerTest#should_answer503_when_databaseIsUnavailable`, `PassageIndexIT#should_giveUp_when_anotherWriterHoldsTheDocument` |
| [REQ-SRCH-10] | **No database connection waits for the embedder.** | `StoreDocumentIT#should_holdNoConnection_when_embedding`: a pool of one still serves a GET while an embedding hangs |
| [REQ-SRCH-11] | **The stack fetches and checks its own model file.** A container that runs once downloads it at a pinned revision into a volume, and fails on another SHA-256. A correct file is not fetched again, a damaged one is. The file is stored under its checksum, so a later stage with another model file does not break an older train | By hand, noted in the PR: a second start with the network off works; a damaged file in the volume is replaced; a wrong checksum in the compose file stops the start |
| [REQ-SRCH-12] | **The stack answers a real search.** The smoke test stores three documents, finds the right one by a paraphrase, and removes them | `scripts/smoke.sh` with the real embedder |
| [REQ-SRCH-13] | **The document slice loads with one command.** `eval/load.py FILE` sends documents through the edge, can be stopped and started again, and fails when one is refused | `eval/test_load.py`; the 300 documents of `small.json` loaded by hand and noted in the PR |
| [REQ-SRCH-14] | **Metrics say where the time goes, logs say nothing about content.** Timers for embedding and for the database, for search and for storing. No question, title or text in any log line | `MetricsIT`; `LogContentIT` searches the captured log for a marker sent in valid and refused questions and documents |

## Out of scope

- Answers from the model, streaming, the queue and the relevance floor: story `v1-answer`.
- Refusing an older write that arrives late. The last commit wins, which is fine for one loader. Stage v3 brings ordered versions and tombstones.
- Recall numbers, chunk-size and index tuning, the exact-scan comparison, load runs and the full 10,000-document load: story `v1-measure`.
- Keyword search (v2), events (v3), access groups and personal data (v4).

## Open decisions

- None. Q1 in `design.md` is decided: Spring's `RestClient`, ADR 0005.
