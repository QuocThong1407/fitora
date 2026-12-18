---
name: fitora-testing
description: Design, add, or diagnose FITORA tests for business behavior, provider adapters, PostgreSQL persistence, and streamed Agent turns. Use when the task requires test evidence or a regression test.
---

# FITORA Testing

Start with the affected acceptance criteria in [REQUIREMENTS.md](../../../docs/REQUIREMENTS.md), the verification rules in [AGENTS.md](../../../AGENTS.md), and nearby tests. Identify the observable behavior or regression before choosing a test boundary.

| Behavior | Test boundary |
| --- | --- |
| Core policies and Fashion rules | Plain Java with deterministic port implementations and controlled clocks where needed. |
| LLM adapter mapping and failures | Controlled provider responses or an HTTP stub. Verify the SDK or transport boundary that changed. |
| Flyway, SQL, or transaction semantics | Real PostgreSQL via the existing Testcontainers setup. |
| HTTP, security, wiring, or streaming | Use the relevant Spring test boundary. Verify actual response events over HTTP when order, delivery, or serialization matters, and validate documented schemas with `OpenApiResponseContract` when changing REST/SSE contracts. |

For an affected Agent turn, pick the cases that prove its requirement:

- **Streaming:** Use controlled intermediate output. Observe separate validated content events before the terminal event. Check that completion follows persistence and that a failure after admission can produce a terminal failure event when delivery is possible.
- **Overlapping turns:** Hold the first turn at a controlled test seam. Verify that a second turn in the same conversation is rejected before streaming and triggers no model or tool call. Release the first turn and verify admission resumes. Use synchronization and bounded waits rather than arbitrary sleeps.
- **Access and retries:** Verify denied access before model or tool execution. Use deterministic provider failures to check the configured attempt budget, deadline, and terminal outcome when these policies change.

Run focused tests first. Use the Windows or CI verification commands documented in AGENTS.md for broader checks, including the Docker requirement for PostgreSQL integration. Report the scenarios covered, exact results, and environmental blockers. Keep live-provider and load-test results separate from deterministic correctness tests.
