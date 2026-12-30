# ask-service — Requirements (as-built)

What the service does today, with evidence. It has no use case yet: those arrive with stage v1.

| ID | Capability | Evidence |
|---|---|---|
| [REQ-ASK-01] | The service reports health with liveness and readiness probes, and is ready only when it reaches its database | `services/ask-service/src/main/resources/application.yml:25-32`, `services/ask-service/src/test/java/org/poc/rag/ask/AskServiceApplicationIT.java` |
| [REQ-ASK-02] | It exports HTTP latency histograms and Tomcat thread gauges for Prometheus, tagged with the application name | `services/ask-service/src/main/resources/application.yml:10-24`, `services/ask-service/src/test/java/org/poc/rag/ask/MetricsIT.java` |
| [REQ-ASK-03] | Errors are answered as ProblemDetail | `services/ask-service/src/main/resources/application.yml:4-6`, `scripts/smoke.sh:9-10` |
