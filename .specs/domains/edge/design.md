# edge — Design (as-built)

> Path `edge/`, no version of its own: each train carries a copy (`scripts/cut-train.sh`), grounded on `f7141d4` 2026-12-30.

## Stack

nginx 1.31 alpine-slim, one server block in `edge/nginx.conf`, mounted read-only (`releases/compose.template.yml:131-142`).

## Behaviour

Flow 1 in [`system/data-flows.md`](../../system/data-flows.md). Closed paths answer 404 at the edge; everything else goes to ask-service.

## Public interface

- **HTTP**: the public entry point of the system.

## Data

None.

## Config / ports

Listens on 80, published on the port in `project.env:4`. A train mounts its own copy through `EDGE_CONF`.
