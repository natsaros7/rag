# releases — Requirements (as-built)

What the delivery and measurement tooling does today, with evidence.

| ID | Capability | Evidence |
|---|---|---|
| [REQ-REL-01] | `stack-up.sh local` builds every service from the working tree and starts the template stack; with a train folder it starts that train's pinned images | `scripts/stack-up.sh:12-24` |
| [REQ-REL-02] | `stack-down.sh` stops the stack and keeps volumes | `scripts/stack-down.sh:2-5` |
| [REQ-REL-03] | Postgres, service and edge containers have fixed CPU and memory limits, and ports bind to 127.0.0.1 | `releases/compose.template.yml:13-14`, `releases/compose.template.yml:31-32`, `releases/compose.template.yml:133-138` |
| [REQ-REL-04] | `smoke.sh` checks through the edge: routing, storing and removing documents, a search by meaning with the real embedding model, a text that model refuses, a streamed answer, and the closed paths | `scripts/smoke.sh:8-63` |
| [REQ-REL-05] | `obs-check.sh` fails when a scrape target is down, Grafana is unhealthy or the dashboard set differs | `scripts/obs-check.sh:8-22` |
| [REQ-REL-06] | CI runs the document slice tests, the build, the stack smoke test and the observability check on every pull request, and starts any train a pull request adds | `.github/workflows/ci.yml:28-32`, `.github/workflows/ci.yml:51-55`, `.github/workflows/ci.yml:89-98` |
| [REQ-REL-07] | A root `pom.xml` change fails the build until each service's marker is updated, so it is not left out of a release | `services/ask-service/src/test/java/org/poc/rag/ask/ParentPomMarkerTest.java`, `services/ask-service/parent-pom.sha256` |
| [REQ-REL-08] | Release steps run from an admin's machine; an image version is never overwritten; a train pins images by digest | `scripts/release.sh:2-6`, `.github/workflows/release.yml`, `scripts/cut-train.sh` |
| [REQ-REL-09] | `load.sh` runs one k6 test against the running stack and appends one journal entry with a verdict; the knee is p95 over 100 ms | `scripts/load.sh:2-5`, `project.env:8-9`, `docs/load/README.md:17-28` |
| [REQ-REL-11] | The stack downloads each model file once, at a pinned revision, and starts only with the pinned SHA-256 | `releases/compose.template.yml:44-116` |
| [REQ-REL-12] | `stack-up.sh` refuses to start without exactly one of the profiles `model` and `stub` | `scripts/stack-up.sh` |
| [REQ-REL-10] | `load.sh` refuses to start while other containers run on the VM | `scripts/load.sh:27-29` |
