---
name: fitora-streaming-api
description: Design, implement, or debug FITORA HTTP streaming turns (FR-13 / ADR 0002), SSE event framing, disconnect handling, and streaming latency metrics. Use only when working on streamed chat delivery or streaming HTTP contracts.
---

# FITORA HTTP Streaming Turns (FR-13)

Read [ADR 0002](../../../docs/adr/0002-streaming-turns-and-single-instance-mvp.md), `FR-13` / `FR-14` / `AC-01` / `AC-04` in [REQUIREMENTS.md](../../../docs/REQUIREMENTS.md), and the Agent Run Flow in [ARCHITECTURE.md](../../../docs/ARCHITECTURE.md). Check Spring Boot 4 / WebMVC streaming APIs via `context7` when version-sensitive details matter.

## Enforce the ADR 0002 boundary

- **Core** emits transport-independent run events (e.g., run accepted, progress, validated content chunks, terminal outcome). Core must never import Spring Web, `SseEmitter`, or HTTP framing types.
- **Bootstrap** translates Core events into HTTP stream framing (e.g., `text/event-stream`), preserves backward compatibility with existing JSON `POST /api/chat` unless a breaking change is approved, and updates `docs/openapi/fitora.yaml`.
- **Pre-stream rejections:** Authentication (`401`), ownership (`404`/`403`), overlapping turn (`409 CONVERSATION_BUSY`, taking precedence over overload), and capacity saturation (`503 RUN_OVERLOADED`) MUST return standard HTTP `application/problem+json` **before** opening the stream, without creating a run, appending a message, or calling a provider/tool.
- **Grounding & commit order:** Never stream raw provider chunks, raw tool arguments, or unverified product facts. Emit validated content incrementally; commit the terminal run state and assistant message to PostgreSQL **before** emitting the success terminal event.
- **Post-admission failures & disconnects:** On provider/tool failure or deadline expiry after stream open, emit a sanitized terminal failure/timeout event when the connection is still writable, then close cleanly. On client disconnect (`IOException`/async error), stop emitting without throwing unhandled errors, and guarantee the conversation advisory lock and admission permit are released once both request and worker finish.

## Observability & verification

- Measure and distinguish `first-event`, `first-content`, and `terminal` latencies alongside run outcome counters without high-cardinality labels (`userId`, `conversationId`, `runId`).
- Verify over real HTTP (Spring Boot test + PostgreSQL Testcontainers) with a deterministic provider: (1) ≥ 2 separate validated content events arrive before the terminal event (`AC-01`), (2) `CONVERSATION_BUSY` and `RUN_OVERLOADED` reject before streaming, (3) post-admission failure/timeout emits a terminal event and releases capacity, and (4) client disconnect does not leak permits or conversation locks.
