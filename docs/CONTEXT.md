# FITORA Project Context

Use this document for project background, objectives, business requirements, and scope. Use [AGENTS.md](../AGENTS.md) for repository workflow and verification rules.

## Project Overview

FITORA is a Spring Boot backend platform for orchestrating AI agents. It is developed for Project 2 at the University of Information Technology, Vietnam National University Ho Chi Minh City (UIT, VNU-HCM). The academic assignment focuses on building a backend for AI agents and evaluating how it behaves under load.

### Business Use Case

Online fashion shoppers can struggle to find products that match an occasion, style preference, and budget. Personalized fashion advice for Gen Z is FITORA's first domain. The planned Fashion Stylist Agent will help shoppers describe what they need in natural language, discover suitable catalog products, and understand why those products fit. Product names, prices, and availability will come from catalog data retrieved by the backend.

### Platform Problem

When each AI feature integrates directly with a model provider, the team can end up duplicating conversation handling, tool execution, and failure handling. Provider-specific code can also spread into business logic. FITORA's design brings these shared concerns into a reusable agent runtime, with explicit contracts, provider adapters, and domain-specific plugins.

### Extensibility and Operational Scalability

- **Extensibility** concerns the changes required to add an agent, tool, domain, or model provider. Evaluate it by showing which modules must change for a representative extension and whether shared contracts can be reused.
- **Operational scalability** concerns how the backend behaves as concurrent agent workloads increase. Evaluate it with repeatable tests under defined resource and performance limits. Report capacity for the configuration tested.

See [Project Objectives](#project-objectives) for the planned evidence in both areas.

### Architecture at a Glance

FITORA uses a modular monolith that runs as one Spring Boot application backed by PostgreSQL. Core owns reusable agent orchestration, Fashion owns the domain rules and tools, Infrastructure implements external adapters, and Bootstrap wires and exposes the application. See [ADR 0001](adr/0001-modular-monolith.md) for the architecture decision and [PROJECT_STATUS.md](../PROJECT_STATUS.md) for what is implemented and what remains open.

## Project Objectives

FITORA aims to demonstrate that a Spring Boot backend can orchestrate AI agents through reusable contracts, support a concrete business workflow, and produce repeatable evidence of its behavior under load.

### Objectives and Evidence

| ID | Objective | Evidence to collect |
| --- | --- | --- |
| OBJ-01 | Keep reusable agent orchestration independent of domain logic and provider SDKs. | Verify module boundaries with architecture tests. Exercise the Core runtime in isolation using implementations of its ports. |
| OBJ-02 | Extend the platform with new agents and tools while enforcing execution policies. | Add both an agent definition and a tool through existing contracts, register them at startup, and run a workflow that invokes the new tool. Show the affected modules and verify that the Core runtime and shared contracts stay unchanged. Test tool permissions, input validation, execution limits, and recorded run outcomes. |
| OBJ-03 | Preserve conversation continuity and keep run outcomes predictable when dependencies fail. | Resume an existing conversation using stored messages, and verify that separate conversations never share context, including two conversations owned by the same user. Exercise provider unavailability, invalid output, timeouts, and tool failures. Verify the recorded run outcome and bounded retries. A failed catalog lookup must not produce invented product facts. |
| OBJ-04 | Validate the platform through an end-to-end Fashion Stylist scenario. | Demonstrate that a natural-language request triggers a catalog lookup and that returned products and prices match the tool results. Include follow-up, missing-information, and no-match scenarios. |
| OBJ-05 | Preserve correctness and enforce workload limits during concurrent execution and overload. | Run concurrent conversations and verify session ownership, context isolation, and valid run states. Exceed the configured concurrency limit and check that excess work receives the documented response. Verify that admitted runs can finish or time out as intended and that the backend resumes accepting work after demand falls. |
| OBJ-06 | Measure sustainable backend capacity for a defined agent workload. | Run a repeatable baseline and an increasing-load scenario with representative conversations and tool calls. Report the highest tested load that meets the agreed thresholds, completed runs per second, p50 and p95 end-to-end latency, error and overload rejection rates, CPU and memory usage, and observed bottlenecks. |
| OBJ-07 | Replace the LLM implementation through the provider contract. | Execute the same agent and tool workflow with one real provider adapter and one deterministic test implementation of the LLM port. Change provider wiring or configuration while keeping the agent business logic and orchestration contracts unchanged. Check that required capabilities are declared and that unsupported capabilities produce an explicit outcome. |

### Evaluation Boundaries

- **Conversation context and storage.** Conversation storage preserves messages across turns. Context selection determines which information the runtime passes to the model for a given run. Verify both continuity and isolation through the behavior in OBJ-03. The technical design defines the storage and selection mechanisms.
- **Concurrent behavior and measured capacity.** OBJ-05 verifies correctness, limits, overload handling, and recovery. OBJ-06 measures how much work the backend sustains within agreed thresholds. Use agent runs as the unit of work for capacity claims and report request rates separately where relevant.
- **Workload and acceptance thresholds.** Before the capacity evaluation, define the test environment and resource limits, the agent workload, the target concurrency or arrival rate used by the load model, the measurement duration, and pass/fail thresholds for latency, successful run throughput, errors, and overload rejections. Record observed concurrency and arrival rate where applicable. Set numeric targets in the nonfunctional requirements and test plan based on the expected workload and available environment.
- **Benchmark modes.** Use a deterministic provider with documented latency and response behavior for repeatable platform measurements. Report a live-provider end-to-end benchmark separately, including provider latency and quota effects. Limit capacity claims to the tested configuration. A horizontal scaling claim requires comparable results across different application instance counts.
- **Provider evidence.** A real adapter and a deterministic test implementation verify that the workflow can switch implementations at the LLM port. Compatibility with a second real provider requires running the workflow against that provider. Treat tool calling, structured output, context limits, and rate limits as provider or model capabilities rather than assumptions of the shared workflow.

See [Project Overview](#project-overview) for context and [Project Status](../PROJECT_STATUS.md) for implementation and verification progress.

## Business Requirements

### Business Problem

Online fashion shoppers may know what they need in everyday terms, such as an outfit for an occasion within a budget. To find suitable products, they often have to translate those needs into catalog filters, compare listings, and decide which products fit. FITORA's first use case is a conversational Fashion Stylist for Gen Z shoppers. It helps shoppers express those preferences and understand why catalog products are suggested.

As the team adds AI-assisted workflows, integrating each feature separately can duplicate work on model integration, conversation handling, tool execution, and failure handling. FITORA addresses that delivery problem with a shared agent backend. Each domain supplies its own rules and tools, and the platform provides reusable execution and integration contracts. The Fashion Stylist is the first planned workflow for evaluating this approach.

### Stakeholders

| Stakeholder | Need |
| --- | --- |
| Gen Z online fashion shoppers | Find suitable catalog products, understand the recommendations, and refine preferences across turns. |
| FITORA developers and maintainers | Add agents and tools, integrate model providers, and diagnose run failures using shared contracts and observable run outcomes. |
| Project evaluators | See a working Fashion Stylist demonstration and repeatable evidence of extensibility, reliability, and capacity under concurrent agent workloads. |

### Expected Business Value

| Expected benefit | Evidence to collect |
| --- | --- |
| Help shoppers narrow product choices and understand recommendations through conversation. | Demonstrate a realistic shopping request and follow-up. Verify that the suggestions match catalog data and reflect the shopper's stated constraints. |
| Reduce duplicated integration and maintenance work when adding AI features. | Show which components change when adding an agent and tool, and which execution and integration contracts are reused. |
| Make provider changes easier when a workflow's required capabilities are available. | Run the same supported workflow through the shared provider contract using the implementations defined in OBJ-07. |
| Give maintainers a basis for planning capacity and responding to overload. | Demonstrate observable run outcomes and document measured capacity under a defined workload. |

These are expected benefits. Claims about reduced shopping time or faster development require a measured comparison.

### Business Requirements

| ID | Requirement | Related objectives |
| --- | --- | --- |
| BR-01 | Shoppers can describe a fashion need in natural language. The Stylist uses relevant details such as occasion, style, and budget to narrow the catalog and briefly explain why the suggested products fit. | OBJ-04 |
| BR-02 | Recommendations use products returned by the catalog. Product names, prices, and availability claims must match the retrieved data. The Stylist must distinguish a search with no suitable matches from a search it could not complete because catalog data was unavailable. | OBJ-03, OBJ-04 |
| BR-03 | Shoppers can refine a request in the same conversation without repeating relevant details. The Stylist asks a focused follow-up when missing information prevents a useful recommendation. Only authorized users may access a conversation. | OBJ-03, OBJ-04 |
| BR-04 | Developers can add an agent and tool through shared contracts while reusing the existing Core runtime. Domain-specific rules stay within their owning domain, and agents may invoke only authorized tools. | OBJ-01, OBJ-02 |
| BR-05 | When capacity is limited, callers can tell whether a request was accepted or rejected. Accepted work has a defined outcome, such as completion, failure, or timeout. Rejected work receives a clear response. Maintainers can observe run outcomes and evaluate capacity through repeatable tests. | OBJ-03, OBJ-05, OBJ-06 |
| BR-06 | Maintainers can add or replace a model provider through the shared provider contract while preserving domain-specific agent logic for workflows the provider supports. When a required capability is unavailable, the platform reports that outcome explicitly. | OBJ-01, OBJ-07 |

### Scope and Follow-up

The first demonstration focuses on fashion advice and catalog discovery. Seeded records can support the demonstration, with the catalog as the source for product facts. Shoppers can browse and filter the public catalog without signing in.

Queueing is an implementation option if asynchronous execution enters scope. Define observable admission and run outcomes in the functional requirements, and workload targets and performance thresholds in the nonfunctional requirements and test plan. Provider-specific capability checks and integration choices belong in technical design. See the [Requirements](REQUIREMENTS.md) and [Project Objectives](#project-objectives).

## Scope and Boundaries

This document defines the planned scope of Project 2. The scope includes the reusable Spring Boot agent backend, a Fashion Stylist demonstration, and evidence from functional and workload testing. See [Project Status](../PROJECT_STATUS.md) for implementation progress.

### In Scope

| Area | Planned deliverable |
| --- | --- |
| Agent platform | A Spring Boot modular monolith with reusable agent orchestration, agent and tool registration at startup, tool contracts, and an LLM provider port. |
| Conversation and run lifecycle | Persist conversation messages and run outcomes, select bounded context for each run, isolate conversations by ownership, and reject overlapping turns as conversation busy. |
| Controlled execution | Validate tool inputs, enforce tool permissions and execution limits, bound timeouts and retries, and distinguish completed, failed, timed-out, and rejected work. Include authentication and authorization for protected workflows. |
| Model integration | Integrate one live LLM provider for the demonstration. Use a deterministic implementation of the same port for repeatable tests and verify that provider selection does not require changes to the agent workflow. |
| Fashion Stylist demonstration | Accept a natural-language request about occasion, style, or budget, look up catalog products through a tool, and explain suggestions using retrieved product facts. Stream turn results to the client. Support follow-up turns, missing information, no matches, and unavailable catalog data. Seeded catalog records are acceptable. |
| Verification and delivery | Deliver a runnable backend demo, architecture and API documentation, and test results. Cover module boundaries, runtime behavior, and database integration. Deploy with Docker on an Ubuntu VM or equivalent environment and evaluate a single backend instance. Collect logs and metrics needed to diagnose runs and report capacity under a defined workload. |

The first implementation slice is [public catalog search by product type and budget](catalog-search-design.md). The completed demonstration also needs the agent runtime, the catalog tool, a live provider, and conversation continuity.

### System Boundaries

- **Platform and domain.** Core owns reusable execution, context policy, and platform ports. Fashion owns catalog rules, Stylist definitions, and fashion tools. Infrastructure implements storage and provider adapters. Bootstrap owns application wiring, provider selection, HTTP contracts, and access controls.
- **Catalog and model.** The catalog supplies product names, prices, and availability. The model interprets the shopper's request and explains suggestions using retrieved facts. A failed lookup and a successful search with no matches are distinct outcomes.
- **Application and dependencies.** FITORA owns admission decisions, run state, and handling failures from tools and providers. PostgreSQL stores project data. The external model provider supplies inference and has its own capabilities and quotas. Platform benchmarks and live-provider measurements are reported separately.

### Previously Deferred — Now Implemented in Code

Fit Advisor, Visual Search, RAG/pgvector product retrieval, and embedded Hazelcast caching (with optional TCP-IP cluster join) were deferred in the initial foundation scope and have since been implemented alongside the core platform. See [agents-and-tools.md](agents-and-tools.md) and [PROJECT_STATUS.md](../PROJECT_STATUS.md) for current evidence.

### Still Deferred Extensions

A separate recommendation service, Redis, message brokers and queued execution, dynamic plugin loading, and a second live LLM provider remain potential extensions. Bring an extension into scope through an accepted requirement or architecture decision.

### Outside Project Scope

Production storefront and mobile application development, checkout and payments, order fulfillment and logistics, and training an LLM or virtual try-on model from scratch are outside the project scope. A minimal demo client may be used to exercise the backend. The accepted deployment design is a modular monolith. Any service split would require a separate architecture decision.

### Open Decisions

| Decision | Resolve in |
| --- | --- |
| Exact Stylist demo scenarios and acceptance criteria beyond the first catalog slice | Functional requirements |
| Live provider and model selection, required capabilities, and provider quotas | Technical design |
| Target workload, test environment, measurement duration, and pass/fail thresholds | Nonfunctional requirements and test plan |
| Stream framing and client disconnect behavior (Slice 1 resolved: `POST /api/chat/stream`, Finish & Persist; token-level provider streaming remains open) | [Run lifecycle](run-lifecycle.md#streaming-lượt-chat-post-apichatstream) and [OpenAPI](openapi/fitora.yaml) |

See [Business Requirements](#business-requirements) for stakeholder needs, [Project Objectives](#project-objectives) for evaluation evidence, and [ADR 0001](adr/0001-modular-monolith.md) for the architecture decision.
