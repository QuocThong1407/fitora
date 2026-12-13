# FITORA Decision Register

This register distinguishes accepted ADRs and owner-confirmed product choices from implementation details, proposals and open decisions. It does not supersede accepted ADRs. See [project status](../PROJECT_STATUS.md) for implemented behavior and verification, [requirements](REQUIREMENTS.md) for intended outcomes and [architecture](ARCHITECTURE.md) for module boundaries.

## Accepted Architecture Decisions

| Decision | Source | Scope |
| --- | --- | --- |
| Modular monolith with four modules and one executable application | [ADR 0001](adr/0001-modular-monolith.md) | Core/Fashion remain plain Java, with adapters in Infrastructure and composition in Bootstrap. |
| Stream an admitted turn, reject overlapping turns for the same conversation, and evaluate the MVP on one instance | [ADR 0002](adr/0002-streaming-turns-and-single-instance-mvp.md) | Streaming and instance-wide admission are not yet implemented. Cross-instance coordination is outside this decision. |

The ADRs record historical decisions; earlier statements describing deferred features or the code present when an ADR was written are historical context, not current status.

## Owner-Confirmed Product Choices

| Area | Confirmed choice | Scope and evidence |
| --- | --- | --- |
| Catalog | Public browsing; product type and inclusive maximum price are optional. Show matching out-of-stock products after in-stock products. Use price as the current within-group ordering; consider sales or positive ratings if suitable data becomes available. | [Catalog design](catalog-search-design.md); [catalog migration](thong-nhat-catalog.md). `fashion.products` is the canonical table. |
| Intent routing | Use LLM-based classification and prioritize size when a request combines size and outfit advice. | Mock routing uses deterministic keywords. Gemini priority currently relies on the classifier prompt and has not been verified live; it is not a deterministic guarantee. |
| Authentication, initial slice | Register with email/password without email verification; issue tokens at registration. JWT access token lasts up to 15 minutes; refresh session lasts seven days, rotates on refresh, supports multiple devices and per-session logout. Refresh token is sent in JSON; password has at least eight characters and at most 72 UTF-8 bytes. | [Authentication guide](thiet-ke-xac-thuc.md). Later verification, login rate limiting and refresh replay handling remain open. |
| Measurements | PATCH keeps omitted fields, clears fields explicitly sent as null; numbers are positive, at most 9999.9, with at most one decimal digit. | [Measurements guide](thu-nghiem-so-do.md). |
| Conversation history | List most recently active conversations first; initially load 20 recent messages in chronological display order and load older messages on request. History is text-only in this slice. | [Local usage](thu-nghiem-router.md#xem-hội-thoại-và-lịch-sử). Current structured agent response data is not persisted for history. |
| Observability | Include logging and monitoring throughout runtime development, beginning with run lifecycle, rather than deferring all instrumentation until final evaluation. | Exact events, tooling and operational policy remain open. |
| Run lifecycle, initial slice | On application restart, mark interrupted in-progress runs `INTERRUPTED` rather than automatically rerunning them. Record technical agent/provider failure as `FAILED` and provide a safe error message. Add `runId` to the chat response and an owner-authorized run status read API. | Implemented as 503 for signaled failures without storing a fallback assistant message. A client that has not received `runId` can look up a run if it supplied a client-generated `requestId`. Recovery remains scoped to one instance. |
| Lost chat response | A client may generate `requestId` before submitting chat, use it to look up its run, and resend the same request without creating a second run. | Scoped per authenticated account. Details and conflict responses are in the [run guide](run-lifecycle.md#tìm-run-khi-mất-response). Legacy requests without `requestId` do not have this guarantee. |

## Proposals and Open Decisions

| Topic | Status and next decision |
| --- | --- |
| Run lifecycle | The synchronous first slice implements RUNNING/COMPLETED/FAILED/INTERRUPTED, atomic message/run writes, 503 for signaled agent failure without storing a fallback message, and owner-only run lookup. The owner selected client-generated request IDs for lost-response lookup and deduplication. Broader outcome taxonomy, actual deadline/timeout and multi-instance recovery remain open. |
| Tool runtime | The opt-in catalog tool defines initial read-only input/output and access rules. Review these with the Fashion developer before enabling the tool by default. The native Gemini adapter has HTTP-stub coverage. Live provider verification, model responses grounded in tool results, and multi-step limits remain open. See [tool runtime](agents-and-tools.md#6-tool-runtime-cho-stylist). |
| Telemetry stack | Actuator/Micrometer, Prometheus, Grafana and tracing are options, not selected services. Decide instrumentation, collection, retention, access, labels, sampling and alerts as needed. |
| Capacity | Numeric workload and targets in [requirements](REQUIREMENTS.md#proposed-performance-baseline) are proposed, not measured or accepted. Confirm reference resources and thresholds before the acceptance run; report mock and live-provider measurements separately. |
| Streaming | Transport/event schema, compatibility with current JSON chat, disconnect behavior and interrupted-run recovery remain open; the accepted streaming and busy principles remain in force. |
| Provider | Gemini adapter and mock provider exist. Selection/verification of the live demonstration model, required capabilities and quota/budget remain open. |
| Execution safety | Exact deadlines, admission limits, retry policy and request retry/idempotency semantics require design. Current Gemini retries are adapter-local and must be reconciled with the planned Core deadline. |
| Future scale patterns | Circuit breaker, dedicated bulkheads, queue, outbox, Redis, event sourcing and multi-instance coordination are possibilities, not approved MVP additions. Assess against measured needs and record architecture changes before implementing them. |

Revisit open decisions when the relevant slice begins. Do not treat a proposal as an accepted requirement or evidence that a feature is present.
