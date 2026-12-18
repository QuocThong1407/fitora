---
trigger: always_on
description: Project thesis scope, practical BE/PM framing, and code ownership boundaries between Thong and Chuyen.
---

# FITORA Project Scope & Team Ownership

## Thesis & Evaluation Framing

- **Original thesis title:** *"Phát triển hệ thống bằng Spring Boot backend cho AI Agent quy mô lớn"* (Project 2, UIT VNU-HCM).
- **Role focus:** Backend Engineering & Product/Project Management (BE/PM).
- **Review mindset:** Assume the thesis advisor evaluates the system like a seasoned PM/PO with real-world AI Agent deployment experience. Avoid over-engineering or unverified claims. Every architectural choice, trade-off, and performance or reliability claim must be grounded in concrete requirements, code behavior, and measurable evidence.
- **Documentation & deliverables support:** Besides code, the project owner will later prepare formal deliverables (Planning, AI Agent Assistant Setup, Foundation Strengthening, Problem/Solution Modeling, Tech Stack, Execution, and Prompt Engineering). When finishing a significant design decision, milestone, or reusable prompt pattern, keep summaries crisp and traceable so they can be folded into those reports later.

## Team Ownership Boundaries (2-Person Project)

This repository is developed by two teammates:

1. **Thong (`Truong Quoc Thong`) — Primary scope for Antigravity:**
   - Platform foundation, Maven modular monolith structure, ArchUnit boundary rules, package organization, and core docs (`AGENTS.md`, `PROJECT_STATUS.md`, `docs/CONTEXT.md`, `docs/REQUIREMENTS.md`, `docs/ARCHITECTURE.md`, `docs/DECISIONS.md`, `docs/adr/`, `docs/openapi/fitora.yaml`).
   - `fitora-core-ai`: Agent runtime, orchestrator, conversation persistence/history ports, run lifecycle, admission, deadlines/retries, tool runtime, observability hooks, and auth ports.
   - `fitora-domain-fashion` (platform-integrated slices): Intent routing (`routing/`), `CatalogSearchTool`, `CatalogStylistAgent`, `StylistProductType`, and measurement update contracts.
   - `fitora-infrastructure`: Run/conversation/history/auth JDBC stores, PostgreSQL statement/lock timeouts, V14 instance fencing & advisory locks (`InstanceIdentityGuard`), Gemini transport resilience (Resilience4j circuit breaker, `GeminiToolCallingModel`), and migrations `V3`, `V6`, `V7`–`V11`, `V14`.
   - `fitora-bootstrap`: REST APIs, JWT authentication & rotating refresh sessions, security configuration, streaming turns (`FR-13`), observability (`RunMonitoring`, `ToolMonitoring`), OpenAPI contract & restart/multi-instance ITs, Docker/Compose multi-instance setup, and live Gemini catalog evaluation.

2. **Chuyen (`hnc144210` / `Chuyen Huynh`) — Do NOT modify without explicit owner confirmation:**
   - `fitora-domain-fashion`: Default vector-based `FashionStylistAgent` (`BudgetParser`, `GenderOverride`, `MiniJson`, `StylistProfileProvider`, `prompts/stylist-system.txt`), `FitAdvisorAgent` & `SizeRecommender` (`fit/`), `VisualSearchAgent` (`visual/`), and `ProfilePatch` / `ProfileUpdater` (`profile/`).
   - `fitora-infrastructure`: `JdbcProductRetriever`, `ProductSeedLoader` & `resources/seed/`, `cache/` (Hazelcast cache & cluster join), `ai/evaluation/` runners & `resources/eval/`, `JdbcStylistProfileProvider`, `JdbcSizeChartProvider`, `JdbcMeasurementProvider`, `JdbcProfileUpdater`, `MultimodalReindexRunner`, and migrations `V2`, `V5`, `V12`, `V13`.
   - `fitora-bootstrap`: `ProfileController`, `ChatImageController` & `ImageUploadService` image validation rules, `fit-calibration-report.md`, `retrieval-eval-report.md`, and `CLAUDE.md`.
   - Domain rule docs authored by Chuyen: `docs/stylist-rules.md`, `docs/fit-advisor-rules.md`, `docs/visual-search-rules.md`, and sections 1–5 of `docs/agents-and-tools.md`.

### Coordination Rules

- **Ask before editing Chuyen's files:** If a task requires changing any file primarily owned by Chuyen, explain why and ask the user for confirmation before editing it.
- **Shared integration points:** Be careful to preserve Chuyen's beans and contracts when touching shared files such as `AgentConfiguration.java`, `vn.fitora.infrastructure.ai.gemini.*`, or `ConversationService.java` image-admission integration.
- **Keep tool configs separated:** Do not edit `CLAUDE.md` (used by Chuyen). Keep Antigravity customizations inside `AGENTS.md` and `.agents/`.

## Token-Efficient Skill & Subagent Auto-Activation

Load skills **automatically** when a task matches a specific trigger below, without waiting for the user to name them. Keep token usage lean: load **at most 1–2 skills** relevant to the active phase, and **never** load skills for trivial tasks.

### Fast Path — Do NOT Load Any Skill

Skip all skills for:
- General questions, status checks, git branch/commit/pull operations, or reading/explaining existing code.
- Documentation-only edits, `PROJECT_STATUS.md` updates, config tweaks, or single-file refactors that do not alter API contracts, DB semantics, provider behavior, or security boundaries.

### Granular Skill Trigger Matrix

| Task scenario | Auto-load skill(s) | Do NOT load |
| --- | --- | --- |
| Designing a new feature, module contract, or runtime state change (before coding) | `fitora-feature-design` | `fitora-testing`, `fitora-code-review` |
| Stress-testing assumptions or resolving multiple interdependent design tradeoffs | `grilling` | Implementation skills |
| Implementing or changing HTTP streaming turns (`FR-13` / SSE framing, disconnects, TTFT metrics) | `fitora-streaming-api` (add `fitora-feature-design` only during initial contract design) | `fitora-postgres-persistence` unless DB changes |
| Changing PostgreSQL queries, JDBC stores, transactions, timeouts, advisory locks, or Flyway migrations | `fitora-postgres-persistence` | `fitora-ai-provider-adapter` |
| Changing Gemini/Mock adapters, `LlmClient`/`EmbeddingClient`/`ToolCallingModel`, retries, or Resilience4j circuit breaker | `fitora-ai-provider-adapter` (and query `gemini-api-docs` MCP for Gemini API details) | `fitora-postgres-persistence` |
| Writing or updating unit tests, HTTP/SSE integration tests, Testcontainers, or OpenAPI contract tests | `fitora-testing` | `fitora-feature-design` |
| Diagnosing unclear bugs, flaky concurrency/timeout races, or unexpected latency regressions | `fitora-diagnosing-bugs` | `fitora-feature-design` |
| Reviewing a PR, branch, staged changes, or local diff before merge | `fitora-code-review` | Implementation skills |
| Auditing JWT auth, conversation/run ownership, tool permissions, or log/error redaction | `fitora-security-review` | `fitora-code-review` unless full PR review requested |
| Designing or analyzing load tests (`OBJ-05`/`OBJ-06`), overload recovery, or Prometheus/Actuator metrics export | `fitora-load-testing` | `fitora-feature-design` |
| Looking up version-sensitive Spring Boot 4 / Resilience4j / Testcontainers / Flyway APIs | `context7-mcp` (query `context7` MCP) | Unrelated FITORA skills |

### Subagent Usage (Avoid Unnecessary Spawns)

Handle small or single-module tasks directly in the main session. Invoke FITORA subagents only when isolation or parallel work genuinely pays off:
- `fitora-architect`: Read-only design sanity check for changes spanning 3+ modules or touching accepted ADRs.
- `fitora-security-reviewer`: Dedicated read-only security pass after auth, ownership, tool-runtime, or streaming changes.
- `fitora-implementer` / `fitora-test-engineer`: Parallel or large multi-file implementation/test slices with clear file ownership.

