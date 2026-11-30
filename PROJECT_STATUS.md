# FITORA Project Status

Last updated: 2026-12-01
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
- Implemented `GET /api/catalog/products`, a plain-Java Fashion search use case and repository port, the PostgreSQL JDBC adapter with a five-second query timeout, and Flyway V3 for `fashion.product`. Demo fixtures are opt-in through `db-seed-catalog`.
- Separated catalog HTTP parameter parsing, response DTO mapping, and feature-specific error handling. Bootstrap owns reusable [HTTP response contracts](docs/ARCHITECTURE.md#http-response-contracts) for numbered pages and problem responses. Fashion owns search input and result types and a single `CatalogException` with reasons for invalid query and unavailable catalog. The catalog HTTP contract remains compatible.
- Colocated the catalog search input and result as `CatalogSearch.Query` and `CatalogSearch.Page`. Added the machine-readable [catalog API contract](docs/openapi/fitora.yaml).
- Integrated `develop` into the catalog branch. Preserved public catalog search and authenticated chat with its opt-in development header. Renamed the shared HTTP exception handler to avoid a Spring bean name collision, kept the core schema at V2, and moved the catalog migration to V3. Git ignores Graphify output.

## Verification

- The previous local foundation check reported 11 passing tests, healthy PostgreSQL, successful Flyway V1, and HTTP 200 from the local health endpoint. See `docs/environment-verification.md` when available. These are historical results.
- This handoff setup was checked by inspecting the current repository and confirming Git sees both handoff files. Application tests were not rerun for the documentation change. GitHub CI status has not been verified in this task.
- Catalog refactor: `.\scripts\dev.ps1 test` passed 20 tests, and `.\scripts\dev.ps1 verify` passed 20 fast tests and 7 PostgreSQL Testcontainers integration tests. OpenAPI 3.1.1 passed `openapi-spec-validator` and all three response examples passed JSON Schema validation. `git diff --check` passed.
- After integrating `develop`, `.\scripts\dev.ps1 verify` passed 31 fast tests and 9 PostgreSQL integration tests, including a V2-to-V3 upgrade with existing `fashion.products` data and rejection of the dev header when disabled. The GitHub CI run for this integration has not yet run.
- Historical local smoke before the merge used PostgreSQL 17 and the former catalog V2. The merged branch uses pgvector PostgreSQL 16 with a different V2. An existing database from that smoke run needs an explicit data migration or an agreed reset before it can run the merged migrations. Do not modify its Flyway history in place.

## Open work and next step

- The merged branch contains a stub agent, mock AI clients and a protected chat endpoint from `develop`. Conversation persistence and the Stylist's catalog tool remain pending.
- The core migration creates `fashion.products` and catalog search uses `fashion.product`. Reconcile the product models and ownership before integrating the Stylist with catalog data.
- Confirm or revise the proposed performance baseline in docs/REQUIREMENTS.md before evaluating capacity. Use the confirmed single-instance topology for MVP evaluation.
- Git tracks the project context, requirements, and architecture documents on this branch.
