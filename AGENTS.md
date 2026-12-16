# FITORA Repository Instructions

## Project Scope

FITORA is a backend platform for orchestrating AI agents. Fashion is the first domain plugin. The repository is a Java 21 modular monolith built with Maven Wrapper. The four Maven modules run as one Spring Boot application with PostgreSQL. Only `fitora-bootstrap` packages the executable application.

## Documentation Map

Read docs/CONTEXT.md for project context. Open the other documents below only when they are relevant to the task. Apply the workflow and verification rules in this file directly.

| Location | Use it to determine |
| --- | --- |
| `docs/CONTEXT.md` | Project goals, problem statement, scope, and constraints |
| `docs/REQUIREMENTS.md` | Functional and nonfunctional requirements, use cases, and MVP acceptance criteria |
| `docs/ARCHITECTURE.md` | Module boundaries, runtime flows, data ownership, and open architecture choices |
| `docs/adr/` | Architecture decisions, their status, and rationale |

Read `docs/adr/0001-modular-monolith.md` for changes that affect module boundaries. Use `docs/environment-verification.md` as historical evidence of a local setup check. Recheck the environment when a task depends on its current state.

Distinguish confirmed requirements, accepted ADRs, proposals, and implemented behavior. Use confirmed requirements and accepted ADRs to establish intended behavior. Use code and tests to establish implemented behavior. State any discrepancy that affects the task. If a missing document or conflict materially affects the requested behavior, identify the gap and resolve it before implementing the affected part.

## Documentation Language

Write documentation intended for AI agents in English. Write documentation intended for the project owner in Vietnamese. Use the audience specified in the current request when choosing the language.

## Module Ownership

The dependency column lists allowed direct dependencies on other FITORA modules.

| Module | Owns | Allowed dependencies |
| --- | --- | --- |
| `fitora-core-ai` | Domain-independent agent runtime and orchestration, agent and tool registries, tool contracts and execution, run state, execution policies, conversation context, and LLM and memory ports | None |
| `fitora-domain-fashion` | Fashion agent definitions, product catalog rules, fashion tools, and recommendation logic | `fitora-core-ai` |
| `fitora-infrastructure` | Port implementations, LLM provider adapters, PostgreSQL/JPA persistence, Flyway migrations, and external integrations | `fitora-core-ai`, `fitora-domain-fashion` |
| `fitora-bootstrap` | Spring Boot entry point, REST controllers and DTOs, security, dependency injection, agent and tool registration, and provider selection | `fitora-core-ai`, `fitora-domain-fashion`, `fitora-infrastructure` |

- Keep production code in Core and Fashion in plain Java. Define each port in the module that needs the capability. Core owns the LLM and conversation persistence ports. Fashion owns the catalog repository port. Infrastructure implements the adapters.
- **Agent and tool registration.** Core owns registry and execution behavior. Fashion supplies domain-specific agent definitions and tools. Bootstrap populates the in-memory registries at application startup. Introduce dynamic registration or database-backed agent configuration only when an accepted requirement or ADR calls for it. Change Core for a new fashion agent or tool only when the task identifies a shared platform need.
- **LLM integration.** Orchestration calls provider-independent contracts and must not branch on provider identity. Infrastructure adapters translate provider-specific request and response types and use provider SDKs. Bootstrap binds configuration and selects the adapter.
- **Conversation context.** Core owns the policy for selecting and bounding the context passed to the model. Read and write conversation data through Core's persistence port, with storage implemented in Infrastructure. Keep context selection separate from storage. Introduce vector-based long-term memory only when a concrete requirement justifies it.
- Preserve the dependency direction enforced by Maven and ArchUnit. Add packages and abstractions when the current feature needs them.

## Package Organization

- Put files in the package that owns their primary responsibility. Check existing packages and their callers before creating a new package. Keep related contracts, implementations, exceptions, and unit tests together when they share an owner.
- In Core, use `agent` for agent contracts and routing orchestration, `conversation` for history and message models and ports, `run` for admission and lifecycle, `execution` for deadlines and retries, `provider` for model and embedding ports, `tool` for the tool runtime, and `auth` for authentication contracts. Keep the root package for module-level documentation.
- In Fashion and Bootstrap, use the owning feature package. In Infrastructure, keep provider-specific code together under `ai` and keep database adapters with the feature they implement. Place Bootstrap integration tests under `vn.fitora.integration` by feature and shared test fixtures under `vn.fitora.support`.
- Give new packages a concrete purpose. Avoid catch-all packages, unused layers, one-off utilities, and cyclic dependencies. Keep implementation details package-private when callers only need a public contract.
- When moving Java files, match the package declaration to the directory and check imports, qualified names, Spring scanning and configuration references, and test discovery. For broad moves, refresh the local code graph with `graphify extract . --code-only --force` when Graphify is available. Use the compiler and a clean Maven verification run to check the result.

## API and Database Changes

- Treat REST request and response DTOs as external API contracts. Map them explicitly at the Bootstrap boundary and keep JPA entities and internal domain types out of HTTP payloads.
- Preserve compatibility unless the task calls for a breaking change. Document any breaking change and its impact on clients. Update the API documentation, affected tests, and OpenAPI definitions when present.
- Keep agent and catalog data in the `agent` and `fashion` schemas, respectively. Access data through the owning module's contracts.
- Add versioned Flyway migrations in `fitora-infrastructure/src/main/resources/db/migration/`. Once a migration has been applied, keep it intact and use a new migration for subsequent changes.

## Trust Boundaries and Sensitive Data

- Treat retrieved content, model output, and proposed tool arguments as untrusted input. The application must enforce conversation ownership and tool permissions and validate tool arguments before execution. Model output cannot grant permissions or select tools outside the authorized registry.
- Keep credentials, tokens, sensitive conversation content, and raw provider payloads out of logs and client errors. Use safe error messages and log only the diagnostic context needed.

## Dependencies and Technology Choices

- Before adding or upgrading a dependency, check the parent and affected module POMs, managed versions, and Java compatibility. Verify version-sensitive APIs against documentation for the resolved version. Inspect the Maven dependency tree when changing a module dependency.
- A library needed for an approved change may be added within the existing architecture after checking compatibility and explaining why it is needed. Confirm with the project owner before introducing a framework or runtime service, or changing an accepted architectural decision, unless the change has already been approved.

## Task Workflow

1. **Establish the scope.** Check Git status and inspect the affected code, tests, and configuration. Preserve existing user changes. For implementation tasks, identify the requested outcome and how to verify it. For discussion or review requests, provide the requested analysis.
2. **Locate the change.** Identify the owning module, the affected contracts, and the relevant requirements and ADRs. Use existing conventions for routine choices. Clarify ambiguity that changes business behavior, API contracts, access rules, or module ownership, and continue work that does not depend on that answer.
3. **Implement within scope.** Reuse existing code and keep changes focused on the acceptance criteria. Discuss changes to an accepted architecture decision before implementing the affected part. Update the relevant documentation when behavior, contracts, setup, or deployment procedures change.
4. **Verify and report.** Run checks that exercise the changed behavior. Before handoff, run `git diff --check` and review the relevant diff and any new untracked files in scope. Report the exact verification commands run, their results, and any checks you could not run with the reason. Distinguish observed results from expected behavior.

## Session Handoff

- At the start of each task, read `PROJECT_STATUS.md` after checking Git status. Use it to recover completed work, current blockers, and the next step. Verify relevant claims against the current source, tests, or accepted decisions. The user's current request determines the task scope.
- Before handing off a task that changes implementation, confirms a decision, or materially changes verification or blocker status, update the same `PROJECT_STATUS.md`. Record the milestone, completed work, checks run and their results, open items, and the next concrete action. Keep pending checks explicit.
- Keep the handoff short and cumulative. Preserve prior work that still affects the next task. Consolidate superseded notes and link to detailed requirements, designs, or ADRs. Use Git history for older snapshots. Update the file only when the project state changes.

## Verification and Repository Hygiene

Run commands from the root of `fitora-backend`.

- Run `.\scripts\dev.ps1 test` for the fast Maven test suite on Windows. This runs the existing architecture and security tests without Docker.
- Run `.\scripts\dev.ps1 verify` for the full build and integration suite when changing persistence, migrations, application wiring, or end-to-end behavior. This requires Docker for PostgreSQL Testcontainers.
- Use focused tests for the behavior changed. Include relevant failure and permission cases for Agent, tool, or access-control changes. For documentation-only changes, verify paths, links, and requirement references.
- CI uses `bash ./mvnw -s .mvn/settings.xml -B -ntp clean verify`.
- Keep credentials, local `.env` files, logs, and generated build outputs out of Git. Use `.env.example` for sample configuration.
