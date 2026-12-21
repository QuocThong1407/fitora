# FITORA Requirements

Status: MVP requirements and a proposed performance baseline. Confirmed decisions are identified in the [decision register](DECISIONS.md); other design choices and numeric targets remain open or proposed as marked. Requirements describe intended behavior, not proof of implementation; see [project status](../PROJECT_STATUS.md) for current evidence.

An **agent run** is one execution of an agent for an admitted request. A **conversation** is the record that connects related turns. The outcomes in this document describe behavior visible to callers or maintainers. The API design will define their representation.

Sources: [Business Requirements](CONTEXT.md#business-requirements), [Project Objectives](CONTEXT.md#project-objectives), and [Scope and Boundaries](CONTEXT.md#scope-and-boundaries).

## Functional Requirements

### Fashion Stylist

| ID | Requirement | Acceptance criteria | Traces to |
| --- | --- | --- | --- |
| FR-01 | Accept a natural-language styling request and use relevant constraints such as occasion, style, product type, and budget. | A request with sufficient information triggers a catalog lookup reflecting the applicable constraints. When a required detail cannot be inferred from the request or conversation, the Stylist asks a focused follow-up and waits for the answer before making recommendations that depend on that detail. | BR-01, BR-03 |
| FR-02 | Use the catalog tool to discover products according to supported search criteria. | With seeded products that differ by type and price, the tool returns only records that match the supplied criteria. The maximum price includes products priced exactly at the budget, including when a shopper says “under” that amount. | BR-01, BR-02 |
| FR-03 | Ground recommendations in retrieved catalog records. | Every recommended product corresponds to a record returned by the tool. Product names, prices, and availability claims agree with that record. The response briefly explains how the recommendations relate to the user's request. | BR-01, BR-02 |
| FR-04 | Distinguish a successful search with no matches from a lookup that could not be completed. | An empty result produces a clear no-match response. A catalog failure or timeout produces an unavailable or incomplete lookup response. Neither response contains invented product facts. | BR-02, BR-05 |

### Public Product Catalog

The first slice lets an unauthenticated shopper browse seeded products and filter by product type and inclusive maximum price. Both filters are optional and combine with AND. Matching in-stock products are listed first. Matching out-of-stock products remain visible with an availability indicator. Within each group, sort by ascending price and use the product code to break ties. Load more returns up to 20 products per request and indicates whether another page exists. A successful empty search, invalid filter, and catalog failure have distinct HTTP outcomes. Example requests, acceptance cases, and the storage model are in the [catalog search design](catalog-search-design.md).

### Conversations and Access

| ID | Requirement | Acceptance criteria | Traces to |
| --- | --- | --- | --- |
| FR-05 | Let an authenticated caller start a conversation and continue it in later requests. Persist user messages for accepted turns and assistant messages when a response is produced. | The caller can continue an existing conversation using its identifier. A follow-up uses relevant stored context without requiring the caller to repeat it. Messages remain available after application restart. | BR-03 |
| FR-06 | Authorize conversation and run access against the authenticated identity and select context within configured limits. | Unauthenticated callers cannot use protected conversation or run operations. An authenticated caller without access cannot read or append to the conversation or read its run data. Denied attempts do not invoke the model or tools. Two conversations owned by the same user keep separate context. Model input respects the configured context bound. | BR-03, BR-05 |

### Agent Execution and Extension

| ID | Requirement | Acceptance criteria | Traces to |
| --- | --- | --- | --- |
| FR-07 | Resolve agent definitions and tools from registries populated at startup. | A new agent definition and tool can be registered through existing contracts and wiring. A representative run resolves the new agent and invokes the new tool without changes to the Core runtime or shared contracts. Unknown agents or tools produce a defined outcome. | BR-04 |
| FR-08 | Enforce an agent's tool permissions and validate tool inputs and outputs against their contracts. | An unauthorized call or malformed input is rejected before the tool executes. An invalid tool result is handled as a tool failure rather than supplied to the model as valid data. | BR-02, BR-04 |
| FR-09 | Run a supported workflow through the selected LLM provider implementation. | The same agent and tool workflow runs with one live adapter and one deterministic test implementation using the same LLM port and unchanged agent logic. A model or provider that lacks a required capability produces an explicit unsupported-capability outcome. | BR-06 |
| FR-10 | Apply configured deadlines and execution limits to admitted runs. Retry eligible failures within policy. | A slow dependency reaches the applicable timeout. A model that repeatedly requests tools cannot exceed the configured execution limit. Transient failures retry only when policy allows and within the attempt budget and remaining run deadline. | BR-04, BR-05 |
| FR-11 | Record a run identifier, its association with the conversation and agent, and its execution outcome. | An admitted run is traceable from acceptance to a terminal outcome such as completion, failure, or timeout. The stored outcome is available for diagnosis and stays consistent if a provider or tool fails. | BR-03, BR-05 |
| FR-12 | Enforce admission limits for concurrent runs and make rejection observable. | After authentication and conversation access checks, an authorized request for a conversation with no active turn receives the defined overload response when the instance is at its configured limit. It does not open a stream, append an accepted turn, or start model or tool execution. FR-14 takes precedence for an overlapping turn. Admitted runs retain valid state, and the backend accepts new work when capacity becomes available. | BR-05 |
| FR-13 | Stream the result of an admitted turn over the original HTTP response. | The stream identifies the run and delivers validated response content incrementally when a response is produced. It can report progress while a model or tool is running. An admitted run with a connected client ends with a completion, failure, or timeout event. Announce completion only after the outcome is committed. Authorization and admission rejections are returned before the stream opens. | BR-01, BR-02, BR-05 |
| FR-14 | Reject overlapping turns in the same conversation while an earlier turn remains active. | After authentication and conversation access checks, the overlapping request receives a conversation-busy outcome even if the instance is at capacity. It does not open a stream, append an accepted turn, or start model or tool execution. A new turn can be admitted after the active run terminates, subject to available instance capacity. | BR-03, BR-05 |

## Nonfunctional Requirements

| ID | Requirement | Verification | Traces to |
| --- | --- | --- | --- |
| NFR-01 | Meet the agreed latency, successful run throughput, and error thresholds for a defined agent workload. | Measure the full agent path on the reference deployment using the platform benchmark below. Report the highest tested load meeting all thresholds and any observed bottleneck. | OBJ-05, OBJ-06 |
| NFR-02 | Bound resource use under excess demand and recover once capacity becomes available. | Exceed the configured admission limit. Verify that in-flight runs remain bounded, rejected requests are counted separately, admitted runs retain valid outcomes, and new work succeeds after the overload subsides. Record CPU and memory during the test. | OBJ-03, OBJ-05, OBJ-06 |
| NFR-03 | Protect conversation data and credentials at application boundaries. | Verify that cross-user access and unauthorized tool calls are denied. Review representative application logs and client error responses for credentials and raw conversation content. Use run identifiers and sanitized diagnostics for troubleshooting. | BR-03, BR-04, OBJ-03 |
| NFR-04 | Make run outcomes diagnosable and workload results reproducible. | Correlate a run with its outcome and relevant dependency timing. Collect counts for admitted, rejected, completed, failed, and timed-out work, along with in-flight runs. Record the application revision, environment, configuration, workload, and provider mode with each benchmark. | BR-05, OBJ-05, OBJ-06 |
| NFR-05 | Preserve module boundaries as the platform evolves. | Run architecture checks and demonstrate agent and tool extension and provider replacement through the existing contracts. The relevant evidence is defined by FR-07 and FR-09. | OBJ-01, OBJ-02, OBJ-07 |
| NFR-06 | Make the demonstration deployable and verifiable in a documented environment. | Start the backend and PostgreSQL on an Ubuntu VM or equivalent Docker environment from the deployment instructions. Apply migrations, check health, and exercise the protected Stylist workflow. | OBJ-03, OBJ-04 |

### Cross-cutting observability and safety

NFR-03 and NFR-04 apply as each runtime capability is implemented, not only during final load testing. Requirements describe outcomes; instrumentation mechanisms and collection infrastructure remain design choices.

- Correlate admitted runs with their outcomes and sanitized diagnostic events. Record the selected agent when known and relevant provider/tool timing and outcomes when those capabilities are implemented. Distinguish technical failure from a valid clarification or empty result; an HTTP success status alone must not be treated as proof of a successful run.
- Make admitted, rejected (including busy and overload), completed, failed, timed-out and in-flight counts distinguishable. Measure run and dependency latency. For streaming, report time to first event, first response content and terminal event separately.
- Do not expose credentials, tokens, raw conversation content, measurements or raw provider payloads through diagnostic logs or client errors. Avoid high-cardinality identifiers such as user, conversation and run IDs as metric labels. Protect management and metrics endpoints.
- Verify representative outcomes and redaction in tests, and record deployment configuration, workload and provider mode with benchmark results. Metric names, storage, retention, sampling, dashboards and alert thresholds are not yet selected.

### Confirmed current product slices

The owner confirmed public read-only catalog search, JWT access and rotating refresh sessions, partial measurement updates, authenticated text-only conversation history, run lifecycle with `requestId` deduplication, `60s` deadline / 2-attempt retry, admission (`10`/instance) with V14 fencing, Stylist product-type clarification, and Slice 1 SSE streaming (`POST /api/chat/stream`). Their detailed behavior and limits are documented in the [decision register](DECISIONS.md) and linked feature guides.

### Proposed Performance Baseline

These are initial targets for discussion and calibration. The MVP evaluation uses one backend instance. Confirm the reference host resources and thresholds before treating a benchmark as acceptance evidence. Record any revisions before the acceptance run.

| Parameter | Proposed baseline |
| --- | --- |
| Environment | One backend instance and PostgreSQL on a reference host with 2 vCPUs and 4 GiB RAM. Generate load from a separate process on another host. Record JVM and database limits and the application revision. |
| Workload | Valid, authorized Stylist turns against a seeded PostgreSQL catalog and independent conversations, including new requests and follow-ups. Drive the full run path with a deterministic provider that issues one catalog tool call and returns a grounded response on a second model call. Use a fixed 200 ms simulated delay per model call. |
| Load and duration | Offer 5 agent run requests per second after a 60-second warm-up. Measure for 10 minutes. Record actual offered load and peak in-flight runs. Follow with separate increasing-load and overload/recovery scenarios. |
| Latency | p95 end-to-end latency of successful runs at or below 2 seconds, measured from request submission to receipt of the terminal event. Report first-event and first-response-content latency separately. |
| Successful throughput | At least 4.95 successful runs per second for the measurement cohort, calculated as successful runs from that cohort divided by the 600-second arrival window. |
| Unsuccessful outcomes | At most 1% of valid requests in the measurement cohort are rejected, fail, time out, or remain unfinished after a 10-second drain. Count each request once and report each outcome separately. |
| Resource use | Record application and database CPU and memory throughout the run. The deployment remains within its configured resource limits without an out-of-memory termination or application restart. |

The proposed baseline applies to the deterministic platform benchmark. Run the live-provider demonstration and end-to-end benchmark separately with an agreed workload and budget. Record model latency, errors, quotas, and any throttling. Report capacity for the measured configurations and compare equivalent runs at different instance counts if horizontal scaling must be demonstrated.

## Use Cases

| ID | Actor and scenario | Expected outcome | Requirements |
| --- | --- | --- | --- |
| UC-01 | A shopper starts a conversation and requests a shirt for class within a budget. | The Stylist searches the catalog, streams the result with an explanation grounded in catalog records, and records the turn and run outcome. | FR-01, FR-02, FR-03, FR-05, FR-11, FR-13 |
| UC-02 | A shopper gives insufficient details, then answers a clarification or refines the budget in the same conversation. | The Stylist asks for a relevant missing detail and uses the supplied answer. A revised budget replaces the previous budget while relevant constraints carry forward. | FR-01, FR-05, FR-06 |
| UC-03 | A shopper requests a search with no matches or searches while the catalog is unavailable. | The response distinguishes an empty result from an incomplete lookup. The response contains no invented product facts. | FR-03, FR-04, FR-08, FR-10 |
| UC-04 | A caller tries to access a conversation or run they are unauthorized to use. | Access is denied before model or tool execution. Other conversations remain isolated. | FR-06, NFR-03 |
| UC-05 | A maintainer registers another agent and tool or switches the configured provider implementation. | The registered workflow runs through shared contracts. Unsupported provider capabilities and unauthorized tool calls produce explicit outcomes. | FR-07, FR-08, FR-09, NFR-05 |
| UC-06 | Callers submit concurrent turns while a provider or tool slows down or the backend reaches its admission limit. | Limits and deadlines apply, outcomes remain traceable, excess work is rejected, overlapping turns receive a conversation-busy outcome, and the backend accepts new work after recovery. | FR-10, FR-11, FR-12, FR-13, FR-14, NFR-01, NFR-02, NFR-04 |

## MVP Acceptance Criteria

The functional tables specify acceptance criteria for individual requirements. Use the following checks to evaluate the full MVP.

| ID | Acceptance check | Required evidence |
| --- | --- | --- |
| AC-01 | Demonstrate a catalog-grounded conversation with a follow-up and test clarification, no matches, and catalog failure. | A live-provider streaming demo and repeatable scenario results for UC-01 through UC-03. With a controlled successful fixture, verify that the client receives at least two separate response-content events before the terminal event. |
| AC-02 | Verify ownership, conversation continuity, and controlled tool execution. | Tests cover unauthenticated and unauthorized access, isolation between conversations, persisted messages, invalid tool inputs and outputs, and denied tool calls. |
| AC-03 | Demonstrate agent and tool extension and provider replacement. | A newly registered agent invokes its tool through the existing runtime. The same supported Stylist workflow runs against the live adapter and deterministic test implementation without changing domain or orchestration logic. |
| AC-04 | Verify run lifecycle, deadlines, retries, and overload recovery. | Tests show distinct completed, failed, and timed-out outcomes for admitted work, conversation-busy for an overlapping turn at capacity and overload for a request to a conversation with no active turn at the same capacity limit, with neither rejection opening a stream, appending an accepted turn, or invoking the model or a tool, terminal failure events after the stream opens, and admission resuming once capacity returns. |
| AC-05 | Run the capacity evaluation against the confirmed baseline and exercise increasing load and overload. | The benchmark report includes the workload, configuration, metrics and thresholds, all outcome categories, and the highest tested passing load. Live-provider measurements are reported separately. |
| AC-06 | Deliver a reproducible deployment and verification record. | A runnable deployment, successful migrations and health checks, an API contract for the delivered endpoints, and recorded architecture, functional, and integration test results. |

## Open Decisions

- Decide whether `FITORA_TOOLS_CATALOG_ENABLED` becomes `true` by default and define any additional Stylist search criteria beyond optional type and inclusive maximum price.
- Decide future streaming enhancements beyond Slice 1 (`POST /api/chat/stream`, Finish & Persist): token-level Gemini `streamGenerateContent` (preserving grounding) and streaming for `POST /api/chat/image`.
- Confirm sustained live-provider benchmark workload, quota/budget, and circuit breaker calibration on `gemini-3.5-flash-lite` (the Vietnamese catalog smoke/eval already passed). Production authentication hardening (login rate limiting, email verification, refresh-token replay revocation) remains open.
- Define per-query DB timeouts for Fashion/tool queries and recovery behavior without a same-ID restart. Initial run states, `requestId` deduplication, and V14 fencing are already implemented.
- Finalize external observability deployment: Prometheus scraping, Grafana dashboards, alert thresholds, retention, and exporting `CacheCounters` / Resilience4j metrics without exposing sensitive data or high-cardinality labels. See [monitoring design](thiet-ke-giam-sat-prometheus-grafana.md).
- Confirm or revise the proposed performance baseline and run formal sustained k6/JMeter load tests (reporting mock and live-provider measurements separately, and 1 vs 2 instances fairly if claiming horizontal scaling). Document queueing separately if asynchronous execution enters scope.
