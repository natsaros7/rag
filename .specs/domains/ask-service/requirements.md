# ask-service — Requirements (as-built)

What the service does today, with evidence.

| ID | Capability | Evidence |
|---|---|---|
| [REQ-ASK-01] | The service reports health with liveness and readiness probes, and is ready only when it reaches its database | `services/ask-service/src/main/resources/application.yml:45-52`, `services/ask-service/src/test/java/org/poc/rag/ask/AskServiceApplicationIT.java` |
| [REQ-ASK-02] | It exports HTTP latency histograms and Tomcat thread gauges for Prometheus, tagged with the application name | `services/ask-service/src/main/resources/application.yml:19-44`, `services/ask-service/src/test/java/org/poc/rag/ask/MetricsIT.java` |
| [REQ-ASK-03] | Errors are answered as ProblemDetail | `services/ask-service/src/main/resources/application.yml:4-6`, `scripts/smoke.sh:9-10`, `services/ask-service/src/main/java/org/poc/rag/ask/adapter/in/web/ProblemHandler.java` |
| [REQ-ASK-04] | A document is stored, replaced as a whole, read and removed by id; invalid, oversized or group-restricted ones are refused before any work | `services/ask-service/src/test/java/org/poc/rag/ask/adapter/in/web/DocumentControllerTest.java`, `services/ask-service/src/test/java/org/poc/rag/ask/DocumentApiIT.java`, `services/ask-service/src/test/java/org/poc/rag/ask/adapter/out/postgres/PassageIndexIT.java` |
| [REQ-ASK-05] | A question returns the nearest passages, best first | `services/ask-service/src/test/java/org/poc/rag/ask/SearchApiIT.java`, `services/ask-service/src/test/java/org/poc/rag/ask/adapter/out/postgres/PassageIndexIT.java` |
| [REQ-ASK-06] | A slow, broken or missing embedder gives 503 in bounded time and changes nothing | `services/ask-service/src/test/java/org/poc/rag/ask/EmbedderDownIT.java`, `services/ask-service/src/test/java/org/poc/rag/ask/adapter/out/embedder/HttpEmbedderTest.java` |
| [REQ-ASK-08] | An answer is streamed with its sources first, says when the documents do not hold it, and names only passages that were sent | `services/ask-service/src/test/java/org/poc/rag/ask/AskApiIT.java`, `services/ask-service/src/test/java/org/poc/rag/ask/application/AskQuestionTest.java`, `services/ask-service/src/test/java/org/poc/rag/ask/domain/CitationsTest.java` |
| [REQ-ASK-09] | One question at a time uses the model, three wait in order, the next gets 503 with `Retry-After`; a client that leaves frees its place | `services/ask-service/src/test/java/org/poc/rag/ask/AskApiIT.java`, `services/ask-service/src/test/java/org/poc/rag/ask/application/ModelSlotTest.java` |
| [REQ-ASK-10] | Document text cannot close its quote in the prompt or bring control tokens of the model | `services/ask-service/src/test/java/org/poc/rag/ask/domain/PromptTest.java` |
| [REQ-ASK-07] | No log line holds text of a question or a document | `services/ask-service/src/test/java/org/poc/rag/ask/LogContentIT.java` |
