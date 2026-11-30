# FITORA Project Status

Last updated: 2026-11-18
Baseline reviewed: `d9ebe5f` (modular monolith foundation)

## Current milestone

Foundation and the first catalog slice are implemented and verified. The [catalog design and local demo instructions](docs/catalog-search-design.md) cover the public API and persistence.

## Prior work and decisions

- Set up the four Maven modules, Java 21, Spring Boot, PostgreSQL Compose, and Flyway. V1 creates the `agent` and `fashion` schemas.
- Added application startup, deny-by-default HTTP security, health checks, ArchUnit, PostgreSQL integration tests, the Windows development script, and the CI workflow.
- Confirmed module ownership: Core owns reusable agent behavior and ports, Fashion owns business rules and tools, Infrastructure implements adapters, and Bootstrap wires the application and exposes HTTP.
- Organized project documentation around CONTEXT.md, REQUIREMENTS.md, and the ADR directory. The accepted foundation ADR is at `docs/adr/0001-modular-monolith.md`. The repository instructions describe the documentation map and this handoff process.

- Refined `AGENTS.md` with startup registry rules, provider and conversation boundaries, REST contract guidance, and applied-migration protection. The context selection algorithm and storage details remain technical design decisions.

- Consolidated the MVP functional requirements, nonfunctional requirements, use cases, and acceptance criteria in docs/REQUIREMENTS.md. The performance baseline is provisional pending calibration and agreement. Removed the former requirements directory and empty documentation directories.

- Consolidated the overview, project objectives, business requirements, and scope in docs/CONTEXT.md. Preserved OBJ-01 through OBJ-07, BR-01 through BR-06, and open scope decisions. AGENTS.md contains the workflow and test-selection rules. Functional requirements link directly to context sections.

- Added docs/ARCHITECTURE.md covering module and port ownership, run flow, persistence and transaction boundaries, security, deployment, and verification. ADR 0002 confirms streamed turn results, rejection of overlapping turns as conversation busy, and single-instance evaluation. REQUIREMENTS.md now includes FR-13 and FR-14. Streaming framing and disconnect behavior remain open.

- Consolidated the repository skill set to six workflows. Feature design, persistence, testing, and security review now reference project requirements and architecture. Code review incorporates targeted dependency checks, and provider guidance verifies actual retry attempts. All six passed the Skill Creator validator and local reference checks.
- Added the seventh repository skill, `fitora-diagnosing-bugs`, for reproducing symptoms, isolating causes, and handing verified fixes to the testing workflow. The Skill Creator validator and all four local reference checks passed.
- Added the standalone `grilling` skill and linked it from the optional design stress test in `fitora-feature-design`. Both skills passed the Skill Creator validator and local reference checks.
- Updated `AGENTS.md` with trust boundaries, dependency review and approval criteria, and diff review before handoff. Checked both documents for whitespace errors.

- Clarified that conversation-busy takes precedence over overload after access checks and added the combined condition to AC-04.

- Confirmed the first slice: a public read-only product search endpoint with independent optional type and maximum price filters. The price cap is inclusive, including the planned Stylist interpretation of “under” a stated amount. Keep matching out-of-stock products and mark them as such. Sort by availability first, price ascending within each availability group, and a stable product identifier for ties. Support load more in batches of up to 20 with an indication that more results exist. Seed PostgreSQL with product identifiers, names, types, VND prices, and availability. Separate an empty search, invalid filters, and catalog failure. Sales and ratings can inform ordering when that data is available.
- Implemented `GET /api/catalog/products`, a plain-Java Fashion search use case and repository port, the PostgreSQL JDBC adapter with a five-second query timeout, and Flyway V2 for `fashion.product`. Demo fixtures are opt-in through `db-seed-catalog`.
- Separated catalog HTTP parameter parsing, response DTO mapping, and feature-specific error handling. Bootstrap owns reusable [HTTP response contracts](docs/ARCHITECTURE.md#http-response-contracts) for numbered pages and problem responses. Fashion owns search input and result types and a single `CatalogException` with reasons for invalid query and unavailable catalog. The catalog HTTP contract remains compatible.
- Colocated the catalog search input and result as `CatalogSearch.Query` and `CatalogSearch.Page`. Added the machine-readable [catalog API contract](docs/openapi/fitora.yaml).

## Verification

- The previous local foundation check reported 11 passing tests, healthy PostgreSQL, successful Flyway V1, and HTTP 200 from the local health endpoint. See `docs/environment-verification.md` when available. These are historical results.
- This handoff setup was checked by inspecting the current repository and confirming Git sees both handoff files. Application tests were not rerun for the documentation change. GitHub CI status has not been verified in this task.
- Catalog refactor: `.\scripts\dev.ps1 test` passed 20 tests, and `.\scripts\dev.ps1 verify` passed 20 fast tests and 7 PostgreSQL Testcontainers integration tests. OpenAPI 3.1.1 passed `openapi-spec-validator` and all three response examples passed JSON Schema validation. `git diff --check` passed.
- Local smoke: the packaged backend upgraded the existing Compose database from V1 to V2. `.\scripts\dev.ps1 db-seed-catalog` inserted 25 products and inserted none on retry. HTTP confirmed the inclusive price boundary, 20 first-page items, two out-of-stock products on page 2 and UTF-8 names. The smoke process and local PostgreSQL were stopped afterward. Remote CI status remains unverified.

## Open work and next step

- Next, design the smallest Stylist turn with a deterministic provider. Define Core agent, tool, and LLM contracts for that path and let a Fashion catalog tool call the existing search use case. The runtime, conversation persistence, and live provider integration are pending.
- Confirm or revise the proposed performance baseline in docs/REQUIREMENTS.md before evaluating capacity. Use the confirmed single-instance topology for MVP evaluation.
- Git tracks the project context, requirements, and architecture documents on this branch.
