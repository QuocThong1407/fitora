# Graph Report - fitora-backend  (2026-11-17)

## Corpus Check
- Corpus is ~15,077 words - fits in a single context window. You may not need a graph.

## Summary
- 306 nodes · 547 edges · 17 communities (10 shown, 7 thin omitted)
- Extraction: 97% EXTRACTED · 3% INFERRED · 0% AMBIGUOUS · INFERRED: 15 edges (avg confidence: 0.9)
- Token cost: 0 input · 0 output

## Community Hubs (Navigation)
- Architecture and Repository Workflows
- Foundation Verification Tests
- MVP Goals and Requirements
- GitHub Actions Verification
- Database and Flyway Configuration
- Local PostgreSQL Compose
- Server and Actuator Settings
- HTTP Security Configuration
- Local Spring Configuration
- Open Technical Decisions
- Spring Boot Entry Point
- FITORA Module Dependencies
- Parent Maven Build

## God Nodes (most connected - your core abstractions)
1. `FITORA Requirements` - 45 edges
2. `FITORA Project Context` - 23 edges
3. `FITORA Repository Instructions` - 19 edges
4. `FITORA Architecture` - 18 edges
5. `BR-05 Observable Capacity and Outcomes` - 12 edges
6. `FoundationIT` - 11 edges
7. `FITORA Project Status` - 11 edges
8. `BR-03 Authorized Follow-Up` - 10 edges
9. `SecurityConfigurationTest` - 9 edges
10. `Completion After Persistence` - 9 edges

## Surprising Connections (you probably didn't know these)
- `FR-08 Tool Permission and Validation` --semantically_similar_to--> `Provider Tool Call Proposals`  [INFERRED] [semantically similar]
  docs/REQUIREMENTS.md → .agents/skills/fitora-ai-provider-adapter/SKILL.md
- `AC-02 Verify Access and Tool Control` --semantically_similar_to--> `Agent Trust Boundaries`  [INFERRED] [semantically similar]
  docs/REQUIREMENTS.md → .agents/skills/fitora-security-review/SKILL.md
- `FR-09 Provider Contract and Capabilities` --semantically_similar_to--> `Provider-Neutral Contract`  [INFERRED] [semantically similar]
  docs/REQUIREMENTS.md → .agents/skills/fitora-ai-provider-adapter/SKILL.md
- `AC-04 Verify Run Lifecycle and Recovery` --semantically_similar_to--> `Stream and Overlap Test Scenarios`  [INFERRED] [semantically similar]
  docs/REQUIREMENTS.md → .agents/skills/fitora-testing/SKILL.md
- `Proposed Catalog Search Slice` --references--> `FR-02 Catalog Search`  [EXTRACTED]
  PROJECT_STATUS.md → docs/REQUIREMENTS.md

## Import Cycles
- None detected.

## Hyperedges (group relationships)
- **Accepted MVP Decisions** — docs_adr_0002_streaming_turns_and_single_instance_mvp_accepted_streaming_over_original_http_response, docs_adr_0002_streaming_turns_and_single_instance_mvp_accepted_conversation_busy_policy, docs_adr_0002_streaming_turns_and_single_instance_mvp_accepted_single_instance_evaluation [EXTRACTED 1.00]
- **Maven Module Dependency Boundaries** — docs_architecture_core_ai_module, docs_architecture_fashion_domain_module, docs_architecture_infrastructure_module, docs_architecture_bootstrap_module [EXTRACTED 1.00]

## Communities (17 total, 7 thin omitted)

### Community 0 - "Architecture and Repository Workflows"
Cohesion: 0.06
Nodes (64): Cumulative Project Handoff, FITORA Repository Instructions, Repository Task Workflow, FITORA LLM Provider Adapters, Provider-Neutral Contract, Provider Tool Call Proposals, SDK Mapping and Attempt Accounting, FITORA Code Review (+56 more)

### Community 1 - "Foundation Verification Tests"
Cohesion: 0.06
Nodes (4): ModuleArchitectureTest, ProtectedController, SecurityConfigurationTest, FoundationIT

### Community 2 - "MVP Goals and Requirements"
Cohesion: 0.13
Nodes (47): BR-01 Conversational Styling, BR-02 Catalog Grounding, BR-03 Authorized Follow-Up, BR-04 Controlled Extension, BR-05 Observable Capacity and Outcomes, BR-06 Provider Capabilities, FITORA Project Context, OBJ-01 Independent Orchestration (+39 more)

### Community 3 - "GitHub Actions Verification"
Cohesion: 0.08
Nodes (25): concurrency, cancel-in-progress, group, jobs, verify, name, on, pull_request (+17 more)

### Community 4 - "Database and Flyway Configuration"
Cohesion: 0.08
Nodes (24): name, hikari, password, url, username, clean-disabled, enabled, locations (+16 more)

### Community 5 - "Local PostgreSQL Compose"
Cohesion: 0.10
Nodes (19): POSTGRES_DB, POSTGRES_PASSWORD, POSTGRES_USER, interval, retries, start_period, test, timeout (+11 more)

### Community 6 - "Server and Actuator Settings"
Cohesion: 0.12
Nodes (16): health, web, include-message, include-stacktrace, include, probes, show-details, management (+8 more)

### Community 9 - "Local Spring Configuration"
Cohesion: 0.29
Nodes (6): import, url, username, spring, config, datasource

### Community 10 - "Open Technical Decisions"
Cohesion: 0.33
Nodes (6): Design Stress Test, Dependent Decision Interview, Grilling, Open Framing, Disconnect and Recovery, Open Technical Design Decisions, Open Provider and API Decisions

### Community 12 - "FITORA Module Dependencies"
Cohesion: 1.00
Nodes (4): vn.fitora:fitora-bootstrap, vn.fitora:fitora-core-ai, vn.fitora:fitora-domain-fashion, vn.fitora:fitora-infrastructure

## Knowledge Gaps
- **6 isolated node(s):** `vn.fitora:fitora-backend`, `Repeatable Bug Reproduction`, `Deterministic Test Boundaries`, `Dependent Decision Interview`, `Repository Task Workflow` (+1 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 90 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **7 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `FITORA Requirements` connect `MVP Goals and Requirements` to `Architecture and Repository Workflows`, `Open Technical Decisions`?**
  _High betweenness centrality (0.069) - this node is a cross-community bridge._
- **What connects `vn.fitora:fitora-backend`, `Repeatable Bug Reproduction`, `Deterministic Test Boundaries` to the rest of the system?**
  _6 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Architecture and Repository Workflows` be split into smaller, more focused modules?**
  _Cohesion score 0.057971014492753624 - nodes in this community are weakly interconnected._
- **Why does `FITORA Repository Instructions` connect `Architecture and Repository Workflows` to `MVP Goals and Requirements`?**
  _High betweenness centrality (0.031) - this node is a cross-community bridge._
- **Should `Foundation Verification Tests` be split into smaller, more focused modules?**
  _Cohesion score 0.06184012066365008 - nodes in this community are weakly interconnected._
- **Why does `FITORA Project Context` connect `MVP Goals and Requirements` to `Architecture and Repository Workflows`?**
  _High betweenness centrality (0.030) - this node is a cross-community bridge._
- **Should `MVP Goals and Requirements` be split into smaller, more focused modules?**
  _Cohesion score 0.12677304964539007 - nodes in this community are weakly interconnected._

## Extraction Notes

- Graph health warning: 36 raw edges had at least one endpoint absent from the extracted node list, and 9 same-endpoint relationships collapsed in the undirected graph.
- Semantic agent token usage was unavailable. The token counters are placeholders. Structural extraction used no model tokens.
- The SQL parser indexed the Flyway migration as a file node. Graphify identified no symbols in the Maven POMs, Java package descriptors, and this migration.
- The generated graphify-out/ directory appears in git status because the repository does not ignore it.
