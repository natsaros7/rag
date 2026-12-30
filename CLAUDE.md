# rag

An assistant that answers from a company's documents and cites its sources, grown in measured stages: a Maven monorepo (parent pom `rag-parent`,
one module per service under `services/`) with hexagonal Spring Boot services behind an nginx edge.
Design: `docs/superpowers/specs/2026-12-30-rag-design.md`. Architecture decisions: `docs/adr/`.
Repo name, ports and the load limit are set in `project.env`; the image name in the compose template and the README repeat some of them.

## Gates

`scripts/gate-env.sh` picks the JDK and the Docker socket on the Mac. The last two gates keep their own exit status.

| Gate | Command | Status |
|---|---|---|
| Document slice tests | `python3 -m unittest discover -s eval` | current |
| Build, unit and integration tests, ArchUnit, coverage | `. scripts/gate-env.sh && TZ=UTC ./mvnw -B -ntp clean verify` | current |
| Stack smoke | `. scripts/gate-env.sh && scripts/stack-up.sh local && scripts/smoke.sh; rc=$?; scripts/stack-down.sh; (exit $rc)` | current |
| Observability | `. scripts/gate-env.sh && COMPOSE_PROFILES=observability scripts/stack-up.sh local && scripts/obs-check.sh; rc=$?; scripts/stack-down.sh; (exit $rc)` | current |
| Contracts | `buf lint` and `buf breaking` | arrives with v3 |

## Document slice

```bash
uv run --no-project eval/build_slice.py DOCUMENTS.parquet QUESTIONS.parquet data/slice    # the script's header says where to get the files
```

## Load (not a gate)

See `docs/load/README.md`. A number reaches a README only from a valid journal entry.

## Release

`scripts/release.sh pr`, merge, `scripts/release.sh tag`, wait for `release.yml`, `scripts/release.sh train`, merge (ADR 0002). Merges need Nikos's word.
