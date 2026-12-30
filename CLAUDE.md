# rag

An assistant that answers from a company's documents and cites its sources, grown in measured stages. The design is in `docs/superpowers/specs/2026-12-30-rag-design.md`. The build gates of its section 9 arrive with the services.

## Gates

| # | Gate | Command | Status |
|---|---|---|---|
| G0 | Document slice tests | `python3 -m unittest discover -s eval` | active |

## Document slice

```bash
uv run --no-project eval/build_slice.py DOCUMENTS.parquet QUESTIONS.parquet data/slice    # the script's header says where to get the files
```
