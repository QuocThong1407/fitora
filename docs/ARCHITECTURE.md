# FITORA Architecture

**Status:** Architecture baseline. The module structure and dependency rules follow the accepted foundation ADR. The execution and data flows below describe the MVP design. The [confirmed MVP decisions](#confirmed-mvp-decisions) define turn delivery, overlapping turns, and the evaluation topology.

Use [CONTEXT.md](CONTEXT.md) for scope, [REQUIREMENTS.md](REQUIREMENTS.md) for intended behavior, [DECISIONS.md](DECISIONS.md) for confirmed choices and open proposals, [ADR 0001](adr/0001-modular-monolith.md) for the foundation decision, and [PROJECT_STATUS.md](../PROJECT_STATUS.md) for implementation status. Repository workflow and verification commands are in [AGENTS.md](../AGENTS.md).

## Architecture Baseline

| Decision | Application in FITORA |
| --- | --- |
| Maven multi-module | One Maven reactor builds four modules. Maven dependencies define which module can compile against another. |
| Modular monolith | The four modules run in one Spring Boot application. Bootstrap produces the executable JAR. Application modules communicate through Java calls in the same process. PostgreSQL and the live LLM provider are external dependencies. |
| Hexagonal architecture | HTTP adapters call application use cases. Core and Fashion define outbound ports for capabilities they need. Infrastructure implements those ports. Bootstrap assembles the concrete application at startup. |

The repository implements public catalog search, JWT authentication, measurement and profile updates, owned conversation history, run lifecycle with V14 fencing and DB timeouts, an opt-in catalog tool runtime with Gemini continuation, embedded Hazelcast caching (optional TCP-IP cluster join), a shared Resilience4j circuit breaker on Gemini calls, three Fashion agents (`FashionStylistAgent` default vector RAG or opt-in `CatalogStylistAgent`, `FitAdvisorAgent`, and `VisualSearchAgent`), synchronous `POST /api/chat` / `POST /api/chat/image`, and Slice 1 SSE streaming on `POST /api/chat/stream`.

Both `POST /api/chat` (JSON) and `POST /api/chat/stream` (SSE `text/event-stream`) share the two-phase admission gate in `ConversationService` (`admit(...)` followed by sync or async `startStream(...)`), checking ownership, `requestId` deduplication, cross-instance V14 conversation advisory locks, and per-instance `Semaphore` capacity before persisting the user turn and starting execution. Core emits transport-independent `RunEvent` records and `AgentStreamSink` callbacks; Bootstrap frames SSE events with `Cache-Control: no-cache` and `X-Accel-Buffering: no`, applying the **Finish & Persist** disconnect policy.

The opt-in Stylist path (`fitora.tools.catalog.enabled=true`) runs one read-only `search_catalog` tool through Core's startup tool registry. Fashion asks one product-type clarification question when type is unclear, enforces the resolved type on the proposal, and grounds the final reply in validated catalog rows. Under streaming, `CatalogStylistAgent` emits the validated catalog summary first and the grounded recommendation second (`AC-01`). See [the catalog tool flow](agents-and-tools.md#6-tool-runtime-cho-stylist).

Admission capacity defaults to 10 held slots per instance (`FITORA_RUN_CAPACITY`) and rejects excess work before creating a run. V14 uses PostgreSQL advisory locks and generation fencing for stable instance IDs and cross-instance same-conversation exclusion. A timed-out worker retains its slot until it exits. Run persistence uses `SET LOCAL` statement/lock timeouts (`3s`/`1s`). Gemini transport wraps chat, text embedding, and image embedding in one shared per-instance Resilience4j circuit breaker with Core owning the `60s` deadline and 2-attempt retry budget. See [run lifecycle](run-lifecycle.md) and [deadline design](thiet-ke-deadline-retry.md).

## Module Boundaries

The arrows below show **compile-time dependencies**. Runtime calls through a port can reach an adapter in Infrastructure while preserving this dependency direction.

```mermaid
flowchart TD
    Bootstrap["fitora-bootstrap"]
    Infrastructure["fitora-infrastructure"]
    Fashion["fitora-domain-fashion"]
    Core["fitora-core-ai"]
    Bootstrap --> Core
    Bootstrap --> Fashion
    Bootstrap --> Infrastructure
    Infrastructure --> Core
    Infrastructure --> Fashion
    Fashion --> Core
```

| Module | Responsibilities | Boundary |
| --- | --- | --- |
| `fitora-core-ai` | Agent and tool contracts, startup registries, orchestration, admission and execution policies, run lifecycle, conversation context selection, and LLM and persistence ports | Production code uses plain Java. Core has no compile-time dependency on another FITORA module. |
| `fitora-domain-fashion` | Stylist definition, fashion instructions, catalog rules, catalog port, and tool implementations | Production code uses plain Java and depends only on Core. The catalog tool uses Fashion services and ports for domain work. |
| `fitora-infrastructure` | LLM and PostgreSQL adapters, database mappings, transactions at persistence boundaries, and Flyway migrations | Implements Core and Fashion contracts. Maps provider SDK and persistence representations before returning results through ports. |
| `fitora-bootstrap` | Spring Boot entry point, HTTP adapters and DTO mapping, Spring Security, runtime configuration, and application wiring | Resolves the authenticated principal, selects the provider, and registers concrete agents and tools at startup. Business and orchestration decisions remain in their owning modules. |

A port belongs to the module that needs the capability. For example, Core owns the LLM port and the contracts for reading and writing conversations and runs. Fashion owns the catalog repository port. Infrastructure implements these ports and Bootstrap supplies the implementations to their consumers.

### HTTP Response Contracts

Bootstrap keeps shared HTTP contracts in `vn.fitora.bootstrap.api`. Numbered load-more endpoints can reuse `PagedResponse<T>` with `items` and a nullable `nextPage`. Each feature owns its item DTO and maps from its application model at the HTTP boundary.

`ApiProblemResponses` produces `application/problem+json` responses with an HTTP status and a machine-readable `code`. `ApiExceptionHandler` maps the shared invalid-request-parameter exception to HTTP 400 with a `parameter` field. Fashion and Infrastructure use `CatalogException` with a reason for expected catalog failures. `CatalogExceptionHandler` maps those reasons and unexpected catalog failures to the same HTTP response format.

Adding a fashion agent or tool should use the existing Core contracts when they cover the workflow. Changes to Core require an identified platform capability that applies beyond the new fashion behavior. Introduce packages and interfaces when the implementation has a concrete use for them.

## Agent Run Flow

The MVP streams one admitted turn over its original HTTP response. Bootstrap owns the HTTP framing. Core emits transport-independent run events. Streaming the response does not require a queued job or a separate polling workflow.

```mermaid
sequenceDiagram
    participant C as Client
    participant H as Bootstrap HTTP adapter
    participant R as Core runtime
    participant S as Persistence ports
    participant L as LLM port
    participant T as Fashion catalog tool
    C->>H: Submit styling turn
    H->>R: Invoke use case with authenticated actor
    R->>S: Check conversation access
    R->>R: Try to reserve conversation and instance capacity
    alt Authorized and admitted
        R->>S: Commit accepted turn and run
        R-->>H: Run accepted with identifier
        H-->>C: Open response stream and send run identifier
        R->>L: Send bounded context and allowed tools
        L-->>R: Tool request or model response
        opt Model requests the catalog tool
            R->>T: Execute after permission and input checks
            T-->>R: Catalog result or lookup failure
            R->>L: Send validated tool result for response generation
        end
        opt Verified response content becomes available
            R-->>H: Emit validated content
            H-->>C: Stream content
        end
        R->>S: Commit terminal outcome and any assistant response
        R-->>H: Emit terminal outcome
        H-->>C: Send terminal event and close stream
    else Access denied, conversation busy, or instance at capacity
        R-->>H: Return rejection reason
        H-->>C: Return an HTTP error before opening the stream
    end
```

- **Admission.** Bootstrap authenticates the caller. Core enforces conversation access with that identity. Reserve both the in-process conversation slot, the V14 PostgreSQL cross-instance conversation advisory lock (`InstanceIdentityGuard`), and instance `Semaphore` capacity before appending the accepted turn or starting model or tool execution. If a turn is active for the same conversation on any instance sharing the database, reject the overlapping request with `CONVERSATION_BUSY` (`409`), taking precedence over `RUN_OVERLOADED` (`503`). Independent conversations execute concurrently within each instance's limit.
- **Context and tools.** Read bounded context for the authorized conversation. The model proposes tool calls. Core resolves the registered tool, checks permission, validates arguments and results, and enforces the run deadline and call limits. Treat unknown tools and invalid data as controlled outcomes.
- **Streaming and grounding.** Emit progress while work is underway and emit response content when it is safe to release. Keep raw tool calls, provider chunks, and unverified product claims behind the application boundary. Product facts must agree with retrieved catalog records before they are sent. A successful empty search and an unavailable catalog remain distinct outcomes.
- **Completion and failure.** Persist the terminal outcome and any completed assistant response before sending a success terminal event. A failure or timeout after the stream opens uses a terminal event. An unexpected stream closure without a terminal event leaves the result unknown to the client. Release reserved capacity on finalization and failure paths, including a failure to persist the accepted run. Failed writes or slow clients must not hold capacity indefinitely.

The diagram shows one representative catalog tool call. The runtime may process additional calls within the configured budget. Transport framing, disconnect behavior, and interrupted-run recovery remain technical design decisions.

## Data and Consistency

| Data | Owner and planned persistence |
| --- | --- |
| Conversations, messages, and run records | Core defines the data and persistence contracts. Infrastructure persists the records in the PostgreSQL `agent` schema. |
| Product catalog | Fashion owns catalog behavior. Infrastructure persists and queries catalog records in the `fashion` schema. |
| Agent and tool registrations | Bootstrap supplies registrations at startup. Core maintains the registries in application memory. |
| Flyway history | Flyway tracks applied migrations in `public`. V1 creates the two application schemas. Feature migrations add tables as needed. |

Use separate, short database transactions for admission and finalization. Keep a database transaction and connection out of the waiting path for provider calls or other remote work. Record the accepted user turn and initial run consistently. Finalize the run and its assistant response consistently so callers do not see a completed run with an unrecorded response. If persistence fails, avoid acknowledging an outcome that was not committed.

The concurrency design must prevent inconsistent message ordering or context when two turns target the same conversation. The run design must also define how interrupted runs are reconciled after an application restart. The schema, transaction implementation, and recovery mechanism belong in technical design.

## External Provider and Security Boundaries

- Bootstrap binds provider configuration and selects the adapter. Infrastructure translates provider-specific types and errors. Core calls provider-independent contracts and handles unsupported capabilities explicitly. A deterministic implementation of the same port supports repeatable integration and workload tests.
- Use a run deadline, per-dependency timeouts, bounded attempts for eligible failures, and limits on model and tool calls. Start a retry only when policy, remaining time, and the safety of repeating the operation allow it.
- Require authorization on protected conversation, run, and tool access. The model's response is untrusted input to the runtime. Bootstrap exposes the [public read-only catalog search](catalog-search-design.md). The Stylist uses the Fashion lookup in process when its tool is implemented.
- Keep credentials outside source control. Use sanitized client errors and diagnostic events. Logs and metric labels should avoid credentials and raw conversation content.

## Observability Design — Current State and Proposed Stack

The owner requested logging and monitoring as cross-cutting work beginning with run lifecycle, not a final-only task. In-process Micrometer metrics and sanitized `runId`-correlated logs are implemented (`fitora.runs.*`, `fitora.admission.*`, `fitora.tools.*`, `fitora.runs.stream.first_event`, `fitora.runs.stream.first_content`, `fitora.runs.stream.disconnected`). Actuator currently exposes only `health`. External scraping, dashboards, and alerting (Prometheus + Grafana) are **proposed next** in [thiet-ke-giam-sat-prometheus-grafana.md](thiet-ke-giam-sat-prometheus-grafana.md) and are not yet deployed.

- Core identifies execution outcomes and emits low-cardinality hooks (`RunObserver`, `ToolObserver`) without importing Spring or a telemetry SDK. Bootstrap wires concrete Micrometer meters; Infrastructure handles dependency logging and circuit breaker transition logs.
- Correlate sanitized run, tool, and streaming diagnostics using `runId` in logs only. Avoid credentials, tokens, message text, measurements, and raw provider payloads. Do not attach `userId`, `conversationId`, or `runId` as metric labels.
- Track admitted, rejected (`busy` vs `overloaded`), completed, failed, timed-out, lingering, and in-flight counts separately; measure run, tool, `first_event`, and `first_content` latency. Pending additions: export `CacheCounters` and Resilience4j circuit breaker state/events to Micrometer.
- Protect management and Prometheus scrape endpoints on an internal port or loopback network. Collection, retention, alerting, and Grafana dashboards remain proposed next work.

### Pattern Assessment — Implemented vs Deferred

Ports/adapters, startup registries, explicit state transitions, run deadlines, bounded retries, single-instance admission (`Semaphore`), V14 PostgreSQL advisory locks/fencing, run-persistence `SET LOCAL` timeouts, a shared Resilience4j circuit breaker for Gemini, and embedded Hazelcast caching (optional TCP-IP cluster join) are implemented. Dedicated bulkheads, message queues/brokers, outbox, Redis, event sourcing, reverse-proxy failover, and Kubernetes remain deferred until measured requirements justify them.

## Deployment and Capacity

The original MVP evaluation topology in ADR 0002 targeted one backend instance with PostgreSQL. The repository also includes the [two-instance Compose configuration](thu-nghiem-hai-backend.md) (`backend-a:8080`, `backend-b:8081`) sharing PostgreSQL and a Hazelcast cluster. Preliminary mock load test notes exist in [ket-qua-load-test.md](ket-qua-load-test.md) and [load-test-concurrent.md](load-test-concurrent.md) (short local runs without a reverse proxy). Formal sustained benchmark targets in [REQUIREMENTS.md](REQUIREMENTS.md#proposed-performance-baseline) remain provisional until measured with k6/JMeter on confirmed host resources.

Track admitted, rejected, completed, failed, and timed-out work, in-flight runs, and provider and tool latency. Measure time to the terminal event for the end-to-end latency target. Report time to first stream event and time to first response content separately. Use a bounded admission policy so overload produces an explicit outcome. Compare application latency and resource use with the deterministic provider separately from the live-provider end-to-end benchmark. Treat the reference environment and thresholds as provisional until confirmed.

For a future multi-instance deployment, define the scope of the admission limit and coordinate any rule that must hold across replicas, including conversation concurrency and provider quota limits. A local registry can hold the same startup definitions on each replica. A local admission counter only measures its own process. Evaluate horizontal scaling by comparing instance counts under equivalent workloads and report shared PostgreSQL and provider bottlenecks.

## Verification

| Architecture claim | Evidence |
| --- | --- |
| Module and provider boundaries | Maven dependencies and ArchUnit checks. Run the same workflow through a live adapter and the deterministic LLM implementation. |
| Conversation ownership and continuity | Test authorized continuation, denied cross-user access, and context isolation. Exercise PostgreSQL persistence with migrations and verify restart behavior where applicable. |
| Controlled execution | Exercise denied and invalid tool calls, invalid results, dependency failure, timeout, bounded retry, and admission saturation followed by recovery. |
| Catalog grounding and streaming | Verify that intermediate content arrives before the terminal event, that product facts agree with tool records before emission, and that a post-admission failure produces a distinct terminal event. Test a successful empty search separately from catalog failure. |
| Capacity | Exercise the full agent path under increasing load and record the highest tested load that meets the agreed thresholds. Report live-provider measurements separately. |

## Confirmed MVP Decisions

| ID | Decision | Consequence |
| --- | --- | --- |
| OPEN-01 | Stream turn results over the original HTTP response. | Bootstrap translates Core events into a client-facing stream. Admission and post-admission failures use different response paths. |
| OPEN-02 | Reject overlapping turns in the same conversation as busy. | A second turn does not start while the first is active. The client can retry after the first run terminates. |
| OPEN-03 | Evaluate the MVP on one backend instance. | Admission and active-conversation coordination are local to that instance. The measured result describes single-instance capacity. |

See [ADR 0002](adr/0002-streaming-turns-and-single-instance-mvp.md) for the decision record.

## Remaining Design Decisions

Slice 1 JWT authentication, run lifecycle/V14 fencing, `requestId` idempotency, catalog tool runtime, and SSE streaming (`POST /api/chat/stream`, Finish & Persist disconnect policy) are implemented. Remaining open decisions include: Prometheus/Grafana deployment and alert thresholds, formal sustained load benchmarks (mock and live Gemini separately), default `FITORA_TOOLS_CATALOG_ENABLED` setting, token-level Gemini `streamGenerateContent` integration, per-query DB timeouts for Fashion/tool queries, production authentication hardening, and reverse-proxy/load-balancer failover. See [REQUIREMENTS.md](REQUIREMENTS.md#open-decisions) and [DECISIONS.md](DECISIONS.md). Record architecture-changing decisions in a new ADR.
