# Steering — Code standards

Index only. The linked sources are authoritative; don't restate them here.

| Topic | Source |
|---|---|
| Gates | spec-rules §7; for people, `CLAUDE.md` `## Gates` |
| Formatting | `.editorconfig:1-15` |
| Compiler warnings, Java and Maven floor, dependency convergence, no SNAPSHOT deps | `pom.xml:82`, `pom.xml:187-197` |
| Architecture rules (enforced) | `services/ask-service/src/test/java/org/poc/rag/ask/ArchitectureTest.java`, `services/ask-service/src/test/resources/archunit.properties:1` |
| Java: `final` locals, constructor injection, records for values, `@ConfigurationProperties` over `@Value` | convention, `services/ask-service/src/main/java/org/poc/rag/ask/AskServiceApplication.java:7` scans for the properties |
| Tests: TDD, `should_doX_when_Y`, `*Test` in surefire and `*IT` in failsafe, jqwik property tests, a real Postgres in every `*IT` | `docs/superpowers/specs/2026-12-30-rag-design.md:363-380`, `pom.xml:86-95` |
| Coverage | JaCoCo line ≥ 85% per module, unit + IT: `pom.xml:165-167` |
| CI | `.github/workflows/ci.yml:28-32`, `.github/workflows/ci.yml:51-55` |
| Known limits taken on purpose | a `shortcut: <limit>, <upgrade trigger>` comment |
| Commits | Conventional Commits, scopes in `docs/superpowers/specs/2026-12-30-rag-design.md:51`; release-please derives versions from them (`release-please-config.json`) |
