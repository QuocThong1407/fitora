---
name: fitora-load-testing
description: Plan, run, or analyze FITORA load tests, capacity benchmarks (OBJ-05/OBJ-06), overload recovery, and operational metrics export. Use only for benchmarking, capacity evaluation, or production-style monitoring setup.
---

# FITORA Load Testing & Capacity Evaluation

Read `OBJ-05`, `OBJ-06`, `NFR-01`, `NFR-02`, `NFR-04`, `AC-05`, and the Proposed Performance Baseline in [REQUIREMENTS.md](../../../docs/REQUIREMENTS.md). Review [thu-nghiem-hai-backend.md](../../../docs/thu-nghiem-hai-backend.md) when testing two backend instances.

## Benchmark discipline (PM/PO-ready evidence)

- **Separate benchmark modes:** Run deterministic/mock-provider benchmarks separately from live Gemini benchmarks. Use deterministic latency (e.g., 200 ms simulated model delay) to measure FITORA backend capacity repeatably; report live-provider latency, quota limits, and Resilience4j circuit breaker transitions separately.
- **Confirm environment & thresholds upfront:** Record exact host CPU/RAM, JVM flags, Hikari pool size, `FITORA_RUN_CAPACITY`, `FITORA_RUN_TIMEOUT`, PostgreSQL limits, Git SHA, and instance count before running. Limit every capacity claim to the exact tested configuration.
- **Required scenarios:**
  1. **Baseline sustained load** (warm-up + sustained window + drain) measuring successful runs/s, p50/p95 end-to-end latency, first-event/first-content latency (when streaming), and error rate.
  2. **Increasing load** to locate the knee/bottleneck (Hikari pool wait, PostgreSQL locks, CPU, heap/GC, virtual threads, or admission cap).
  3. **Overload & recovery** exceeding `FITORA_RUN_CAPACITY`: verify in-flight runs stay bounded, `CONVERSATION_BUSY` and `RUN_OVERLOADED` are counted separately, admitted runs finish cleanly, and traffic recovers once demand drops.
  4. **Multi-instance comparison** (only if making horizontal scaling claims): compare 1 vs 2 instances under equivalent load and report shared PostgreSQL/advisory-lock or provider bottlenecks.

## Safe observability

- Keep management/metrics endpoints protected or restricted to internal/loopback networks. Never attach `userId`, `conversationId`, or `runId` as metric labels, and never log credentials, tokens, or raw conversation text under load.
