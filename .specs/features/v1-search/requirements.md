# v1-search Stage v1, part 1: documents in, passages out — Requirements

Status: Proposed

Tracker: none. Branch `orch/v1-search/integration`. Size M.

## Why

Verified on `build/specter` 2026-12-30 (`c6df0c3`): ask-service has no use case (`.specs/domains/ask-service/requirements.md`), and its database
has no table. The approved design is `docs/superpowers/specs/2026-12-30-rag-design.md` (§5, §6). Stage v1 is split in three stories, each with
something to show: this one finds passages, `v1-answer` writes answers from them, and `v1-measure` tunes and measures both.

Tried on 2026-12-30 with the pinned embedder and all 10,000 documents of `rag-slice-1`:

- Chunks of at most 1,200 characters plus a title of at most 120 make 50,663 chunks: 299 tokens in the middle, 381 at p95. That is inside the
  design's 150 to 350 for most chunks, without asking a tokenizer.
- 20 of those chunks are over the model's 512 tokens. The embedder refuses such a text with a 400. It does not cut it silently, as design §5.4 says.
- Titles run up to 6,344 characters, so an uncapped title prefix would fill a chunk on its own.
- `pgvector/pgvector:1.0.0-pg19` exists for arm64 and amd64.

## User story

As an employee, I want the passages that match my question by meaning, so that I find a document without knowing its words.

## Requirements

| ID | Requirement | Acceptance |
|---|---|---|
| [REQ-SRCH-01] | **A stored document is searchable at once.** `PUT /api/documents/{id}` with `{title, text, source}` answers 200 with the id and version after its chunks are committed | `DocumentApiIT#should_findPassage_when_documentWasPut` |
| [REQ-SRCH-02] | **A new version replaces the old one whole.** A second PUT raises the version by one, and no chunk of the old text stays. A search running meanwhile sees either the old or the new document. Of two PUTs at once, one wins whole | `PassageIndexIT#should_leaveOnlyNewChunks_when_documentIsReplaced`, `#should_keepOneWholeVersion_when_putConcurrently` |
| [REQ-SRCH-03] | **Documents can be read and removed.** GET answers 200 with version, title, source and chunk count, or 404. DELETE answers 204 and removes the chunks, also when the document does not exist | `DocumentApiIT#should_notFindPassage_when_documentWasDeleted`, `#should_answer204_when_deletingUnknownDocument` |
| [REQ-SRCH-04] | **Bad documents are refused before any work.** Text over 200 KB of UTF-8 is 413. An empty title or text, a missing source, or an id outside `[A-Za-z0-9_-]{1,100}` is 400 | `DocumentControllerTest`, one case each and both sides of the size limit; no call reaches the embedder |
| [REQ-SRCH-05] | **Access groups are refused, not ignored.** A PUT with a `groups` field is 400 until v4 enforces it, because storing it quietly would publish a restricted document to everyone | `DocumentControllerTest#should_answer400_when_groupsAreSent` |
| [REQ-SRCH-06] | **Chunks end at natural places.** At most 1,200 characters, cut at a paragraph, else a line, else a sentence, else the limit, never inside a surrogate pair. Joined again they give the original text. The first 120 characters of the title go in front of each for the embedding | `ChunkerTest`; jqwik over random text: no text lost, no chunk empty or over the limit |
| [REQ-SRCH-07] | **A chunk too long for the embedder is halved, not lost.** When the embedder refuses a text for its length, the chunk is split in two and both are tried | `StoreDocumentTest#should_splitChunk_when_embedderRefusesLength` |
| [REQ-SRCH-08] | **Search ranks by meaning.** `POST /api/search` with `{question, limit?}` answers 200 with passages, best first: document id, title, source, position, text and similarity. The limit is 1 to 50, 5 by default. A question has 3 to 1,000 characters after trimming, else 400 | `SearchApiIT`: known vectors come back in the order an exact scan gives; `#should_return50_when_limitIs50` with more chunks than that |
| [REQ-SRCH-09] | **A stopped embedder gives 503 and changes nothing.** Search and PUT answer 503 as ProblemDetail within 6 s, or 35 s for a PUT; the stored version stays. GET, DELETE and readiness keep working | `EmbedderDownIT` |
| [REQ-SRCH-10] | **No database connection waits for the embedder.** | `StoreDocumentIT#should_holdNoConnection_when_embedding`: a pool of one still serves a GET while an embedding hangs |
| [REQ-SRCH-11] | **Model files are fetched and checked by a script.** `scripts/models.sh` downloads the files in `models/manifest.txt` at a pinned revision and refuses one with another SHA-256. A file already there and correct is not fetched again | `scripts/models.sh` run twice in CI; a tampered file makes it exit 1 |
| [REQ-SRCH-12] | **The stack answers a real search.** The smoke test stores three documents, finds the right one by a paraphrase, and removes them | `scripts/smoke.sh` with the real embedder |
| [REQ-SRCH-13] | **The document slice loads with one command.** `eval/load.py FILE` sends documents through the edge, can be stopped and started again, and fails when one is refused | `eval/test_load.py`; the 300 documents of `small.json` loaded by hand and noted in the PR |
| [REQ-SRCH-14] | **Metrics say where the time goes, logs say nothing about content.** Timers for embedding and for the database, for search and for storing. No question, title or text in any log line | `MetricsIT`; `LogContentIT` searches the captured log for a marker sent in a question and in a document |

## Out of scope

- Answers from the model, streaming, the queue and the relevance floor: story `v1-answer`.
- Recall numbers, chunk-size and index tuning, the exact-scan comparison, load runs and the full 10,000-document load: story `v1-measure`.
- Keyword search (v2), events (v3), access groups and personal data (v4).

## Open decisions

- Q1 in `design.md`: Spring AI, or Spring's own HTTP client, for the two model calls. For the maintainer.
