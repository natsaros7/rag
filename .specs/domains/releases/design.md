# releases — Design (as-built)

> Paths `releases/`, `scripts/`, `load/`, `observability/`, `docs/load/`, `.github/`, `project.env`; grounded on `f7141d4` 2026-12-30.
> Decisions: [ADR 0001](../../../docs/adr/0001-monorepo-with-release-trains.md), [ADR 0002](../../../docs/adr/0002-release-steps-from-a-script.md).

## Stack

Docker Compose, bash, k6, Prometheus, Grafana, cAdvisor, GitHub Actions, release-please.

## Behaviour

- Name, ports and the load limit come from `project.env`; `scripts/lib.sh` loads it for every script.
- Release: flow 2 in [`system/data-flows.md`](../../system/data-flows.md).
- `load/lib.js` is the harness and stays the same in every stage; `load/main.js` holds the traffic. Until v1 it asks for an unknown path, so its numbers mean nothing.

- Every stack needs one profile of `model` (the real language model, a 1.3 GB download) and `stub` (a fixed answer, for the gates). A train carries `model`.

## Public interface

- **Scripts**: `stack-up.sh`, `stack-down.sh`, `smoke.sh`, `obs-check.sh`, `load.sh`, `release.sh`.

## Data

Volumes `pgdata` (Postgres), `models` (model files, each under its checksum) and `promdata` (Prometheus), kept by `stack-down.sh`.

## Config / ports

[`system/architecture.md`](../../system/architecture.md).
