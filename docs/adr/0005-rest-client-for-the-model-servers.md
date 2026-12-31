# 0005. Spring's RestClient for the model servers

- Status: Accepted
- Date: 2026-12-31

## Context

ask-service makes two kinds of HTTP call to llama.cpp: embed some texts, and stream an answer. Both use its OpenAI-compatible API. The design chose
Spring AI 2.1 as the client. Tried on 2026-12-30, `spring-ai-openai` 2.1.1 fails this repo's dependency check, because it brings two versions of a JSON
schema library.

## Options

| Option | Why it lost or won |
|---|---|
| Spring AI | A familiar name in the Java world, with a ready streaming client. Needs version overrides that must be kept up to date, and adds the OpenAI SDK, OkHttp, the Kotlin runtime and a second Jackson. Rejected for two calls. |
| Spring's `RestClient` | Already there with Spring Boot. The adapters read the event stream and map errors themselves. Chosen. |

## Decision

- One adapter per model server, behind the ports `Embedder` and `AnswerModel`. Nothing outside the adapters knows the servers' JSON.
- The answer adapter uses `SimpleClientHttpRequestFactory`, because its read timeout measures silence between reads. The JDK client, which Spring Boot
  picks by default, has no such limit.

## Consequences

- No new dependency, and timeouts, closing and errors are visible in our own code and tests.
- We maintain a small reader for server-sent events.
- This repo does not show Spring AI. Another model provider means a new adapter, not a setting.
