# FITORA Project Status

Last updated: 2026-11-11
Baseline reviewed: `d9ebe5f` (modular monolith foundation)

## Current milestone

Foundation is implemented. Requirements and MVP scope are being clarified before feature implementation.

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
- Updated `AGENTS.md` with trust boundaries, dependency review and approval criteria, and diff review before handoff. Checked both documents for whitespace errors and verified the three core documentation paths exist locally and are ignored by Git.

## Verification

- The previous local foundation check reported 11 passing tests, healthy PostgreSQL, successful Flyway V1, and HTTP 200 from the local health endpoint. See `docs/environment-verification.md` when available. These are historical results.
- This handoff setup was checked by inspecting the current repository and confirming Git sees both handoff files. Application tests were not rerun for the documentation change. GitHub CI status has not been verified in this task.

## Open work and next step

- Core and Fashion are still skeletons. Catalog, agent runtime, and provider integration have not been implemented.
- Review and confirm the proposed MVP scenario and acceptance criteria in `docs/REQUIREMENTS.md`. A proposed first slice is catalog search by product type and budget. Whether MVP includes a public catalog API is still open.
- Confirm or revise the proposed performance baseline in docs/REQUIREMENTS.md before evaluating capacity. Use the confirmed single-instance topology for MVP evaluation.
- The project context, requirements, and architecture documents exist locally and are ignored by Git. If a referenced document is absent in another checkout, use the available source and tests to establish current behavior and clarify any missing requirement that affects the task.
