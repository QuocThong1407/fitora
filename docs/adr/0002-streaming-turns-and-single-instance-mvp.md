# ADR 0002 — Streaming Turns and Single-Instance MVP

- Status: Accepted
- Date: 2026-11-10

## Context

The foundation in [ADR 0001](0001-modular-monolith.md) established a modular monolith and deferred streaming. The project owner has now selected the turn delivery, overlapping-turn policy, and evaluation topology for the MVP.

## Decision

1. Stream an admitted turn's results over the original HTTP response. Bootstrap owns transport framing, and Core emits transport-independent run events.
2. Reject an overlapping turn in the same conversation with a conversation-busy outcome. The client may retry after the active turn terminates.
3. Evaluate capacity with one backend instance and PostgreSQL. Concurrency limits and active-conversation coordination apply within that instance.

## Consequences

Admission rejections are returned before streaming starts. Failures after streaming starts are conveyed as terminal events when delivery is possible. The backend persists a successful outcome before announcing completion. The evaluation measures time to terminal result and reports first-event and first-content latency separately.

Streaming framing, client disconnect policy, and recovery of interrupted runs remain open design decisions. Any future deployment with multiple replicas must revisit coordination of same-conversation execution and shared limits.

See [Architecture](../ARCHITECTURE.md#confirmed-mvp-decisions) and [Requirements](../REQUIREMENTS.md).
