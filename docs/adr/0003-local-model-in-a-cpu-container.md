# 0003. Local models in containers, on the CPU

- Status: Accepted
- Date: 2026-12-30

## Context

The system needs a model that writes answers and one that turns text into vectors. The repo is public, must cost nothing to run, and its numbers have to be
repeatable from a clone. Docker on macOS cannot use the Mac's GPU. The design is `docs/superpowers/specs/2026-12-30-rag-design.md` (§4.2, §5.6).

## Options

| Option | Why it lost or won |
|---|---|
| A hosted model API | Best answers. Costs money and sends documents out. Rejected. |
| A model on the Mac itself, with its GPU | Several times faster, but not repeatable elsewhere and outside the container limits. Kept as a switch for demos (`MODEL_BASE_URL`), never for published numbers. |
| llama.cpp servers in containers, CPU only | Slow, but the same on any machine and in CI, with fixed limits, so stages compare. Chosen. |

## Decision

- Two llama.cpp containers, pinned by digest: one for answers (Qwen3.5-2B, 4-bit) and one for vectors (bge-small-en-v1.5, 8-bit).
- The stack downloads each model file once, from a pinned revision into a volume, and checks its SHA-256. Files are never committed or baked into an image.
- The answer model gets 4 CPUs, 3 GB, one question at a time, and its own prompt cache off. The numbers behind this are in `docs/eval/2026-12-30-model-fit.md`.

## Consequences

- The answer model is the limit of the system: about 12 answers a minute in the first measurements, which stage v1 replaces.
- A first start downloads 1.3 GB. The embedding model alone is 37 MB, so the stack checks use it for real and stub the answer model. Only the check of a release train runs both.
- Changing the embedding model means embedding every document again.
