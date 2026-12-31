# eval — Design (as-built)

> Paths `eval/`, `docs/eval/`; grounded on `f7141d4` 2026-12-30.
> Design: `docs/superpowers/specs/2026-12-30-rag-design.md:338-362`. Measurements: [`docs/eval/2026-12-30-model-fit.md`](../../../docs/eval/2026-12-30-model-fit.md).

## Stack

Python 3 standard library for the choices, `pyarrow` (pinned in the script's header) to read the source files. Tests: `unittest`.

## Behaviour

`eval/build_slice.py` checks the two source files by SHA-256, chooses documents and questions by hashing their ids, and writes the slice.
The same inputs give the same files. Nothing in the running system calls it.

`eval/load.py` sends a slice through the edge. It skips stored documents, tries again while the service is unavailable, and stops with an error at a refused one.

## Public interface

- **Release `rag-slice-1`** on GitHub: `documents.jsonl.gz`, `questions.json`, `small.json`, `near-duplicates.json`, `README.md` with the licence.

## Data

`data/slice/` on a developer's machine, ignored by git.

## Config / ports

None.
