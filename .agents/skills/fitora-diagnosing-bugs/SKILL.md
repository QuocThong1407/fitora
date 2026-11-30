---
name: fitora-diagnosing-bugs
description: Diagnose FITORA bugs with an unclear cause, intermittent failures, or performance regressions. Use to reproduce a symptom, test competing explanations, and verify the cause before fixing it.
---

# FITORA Bug Diagnosis

Use [AGENTS.md](../../../AGENTS.md) for repository workflow and verification. Read the affected requirement in [REQUIREMENTS.md](../../../docs/REQUIREMENTS.md) and the relevant boundary in [ARCHITECTURE.md](../../../docs/ARCHITECTURE.md). Check whether the behavior is implemented and distinguish the reported symptom from its suspected cause.

## Reproduce the symptom

- Record the expected and observed behavior, affected revision, and relevant input and environment. Choose the smallest repeatable check that reaches the failing path. Use an existing test, a local HTTP request, a deterministic provider fixture, or PostgreSQL Testcontainers as appropriate.
- Make the check fail on the specific symptom and run it before editing. Minimize the setup while confirming that the failure remains the same. For intermittent failures, control the relevant timing or dependency response and record the reproduction rate under a bounded number of attempts.
- Use local or isolated test environments and synthetic or redacted inputs. Keep credentials and raw conversation data out of commands, logs, fixtures, and reports. If the failure cannot be reproduced, report the checks and results, then ask for the smallest missing input, trace, or environment detail. Label any remaining explanation as a hypothesis.

## Isolate the cause

Trace the failing request through the affected boundaries. For a non-obvious failure, compare plausible explanations and state what evidence would rule each one out. Change one variable at a time. Prefer a focused test or a controlled dependency response. If instrumentation is needed, keep it temporary, narrowly scoped, and free of sensitive data.

| Symptom | Useful distinction |
| --- | --- |
| Two turns in one conversation are accepted | Use a controlled pause in the first turn. Distinguish an ownership or conversation lookup error from a race in checking and reserving the conversation slot. |
| A stream ends early or reports success incorrectly | Compare emitted events with persisted run outcomes. Distinguish a provider failure, a persistence failure, and a client disconnect. Check when the terminal event is sent and when admission capacity is released. |
| Runs time out or make more model calls than expected | Compare the Core attempt budget with actual outbound calls. Distinguish adapter or SDK retries from the runtime retry policy. |
| Runs or streams are slower | Establish a comparable baseline on the same workload and configuration. Measure time to first event, first response content, and terminal outcome separately. Use a deterministic provider to help separate backend delay from live-provider delay. Check database wait or dependency timing only where the evidence points. |

## Fix and verify

If implementation is in scope, make the smallest change that addresses the demonstrated cause. Use [fitora-testing](../fitora-testing/SKILL.md) to choose a regression test boundary. When feasible, verify that the same check fails before the fix and passes after it. Rerun the original scenario, including any timing or workload that mattered, and remove temporary instrumentation.

Report the symptom, evidence for the cause, changes made if any, exact checks and outcomes, and unresolved gaps. Distinguish a verified fix from a plausible change whose original failure remains unverified.
