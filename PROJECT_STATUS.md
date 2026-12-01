# FITORA Project Status

Last updated: 2026-12-02
Source reviewed: origin/develop at 446fbbd (merge of the unified catalog branch)

## Current milestone

The modular foundation, public catalog search, unified product storage, and an initial agent/provider prototype are implemented. The prototype and search adapters are components toward the proposed MVP. They do not yet deliver the complete Stylist workflow described in [requirements](docs/REQUIREMENTS.md) and [architecture](docs/ARCHITECTURE.md).

## Implemented work

- Bootstrap runs the four-module Spring Boot application. Java 21, Maven Wrapper, PostgreSQL with pgvector, Flyway, health checks, deny-by-default security, ArchUnit, and CI configuration are present.
- Public GET /api/catalog/products filters by type and inclusive maximum price, orders available products first, and paginates. Fashion owns CatalogSearch and its repository port. Infrastructure reads fashion.products. See [catalog design](docs/catalog-search-design.md) and [OpenAPI](docs/openapi/fitora.yaml). The local demo seed is opt-in.
- Core contains plain-Java Agent, request/response, LlmClient, EmbeddingClient and an AgentOrchestrator using an intent classifier and registry. Bootstrap registers FashionStylistAgent, StubAgent and FitAdvisorAgent and exposes authenticated POST /api/chat. The Fashion classifier calls the selected LLM for size or outfit intent; ambiguous results ask for clarification and classifier errors yield a safe response.
- Infrastructure has mock and Gemini chat/embedding implementations. Mock is the default. Gemini uses HTTP with timeouts and adapter-local retries. FashionStylistAgent calls embeddings, vector retrieval and the LLM; it is a prototype rather than the approved tool-based workflow.
- An opt-in seed loader reads product JSON with explicit demo stock and type, obtains 768-dimensional embeddings outside the write transaction, and writes fashion.products and fashion.product_embeddings. ProductRetriever uses pgvector cosine distance with gender, price and style-tag filters. Flyway V6 copies V3 catalog rows into fashion.products and removes the old table.
- Authentication currently permits an opt-in X-User-Id development filter. It is disabled by default. JWT and conversation ownership enforcement are not implemented.

## Design assessment

- Agent and provider interfaces in Core, Fashion catalog contracts, and Infrastructure implementations follow the intended dependency direction. They are an initial prototype. FR-07–FR-14 and accepted [ADR 0002](docs/adr/0002-streaming-turns-and-single-instance-mvp.md) still require runtime behavior and contracts for tool permissions and validation, provider capabilities, bounded retries and deadlines, persisted run outcomes, admission, conversation ownership, streaming, and concurrent-turn rejection.
- The project owner selected fashion.products as the canonical product table and approved demo stock on 2026-12-01. V6 keeps existing UUIDs and embeddings, copies legacy catalog rows, and leaves pre-existing products with unknown stock hidden from the public API until their stock is set. See [catalog migration](docs/thong-nhat-catalog.md).
- On 2026-12-01 the project owner chose structured product-type and inclusive maximum-price filters for the first Stylist workflow. Both filters are optional; preserve in-stock-first ordering and show matching out-of-stock products. Evaluate vector search for later integration; it is not part of the first workflow. The first slice must not claim a product fits an occasion or style without supporting catalog data. Confirm image attachment scope separately.
- The Stylist added on develop instead always uses vector retrieval with no filters; the retriever does not return availability and excludes products without embeddings. Its free-text output is not fully grounded. Reconcile this prototype with the approved first workflow before relying on it for product advice. Fit Advisor and its profile-gender migration also arrived on develop.
- The owner approved LLM-based intent classification and prioritizing size for mixed size/outfit requests. Gemini priority is an LLM instruction, not a deterministic guarantee. Mock mode uses a limited deterministic keyword classifier and produces an explicitly simulated empty Stylist response; mock embeddings do not model semantic similarity. Live-provider routing and real mixed-intent accuracy remain unverified. The classifier prompt covers current Fashion intents only; new intents require classifier support.
- GeminiHttp retries HTTP 429/503 inside Infrastructure independently of a Core run deadline. Review retry ownership against [architecture](docs/ARCHITECTURE.md) before production workflow integration.
- specs/001-agent-contract.md is historical and says Gemini is not implemented. Current source includes the adapter. Its POST /api/chat returns one JSON response, whereas ADR 0002 requires streamed admitted turns. Decide how to evolve that external API without silently breaking clients.
- Previous catalog smoke used PostgreSQL 17 and a different V2. Current Compose uses pgvector PostgreSQL 16 and V2 core schema. Existing local data requires a planned migration or agreed reset. Do not rewrite applied Flyway history.

## Verification

- At the catalog/develop integration, .\scripts\dev.ps1 verify passed 31 fast tests and 9 PostgreSQL integration tests, including V2-to-V3 upgrade and security. This predates commits adding Gemini, seed and vector retrieval.
- Current revision 025a8a4 was assessed by reading source, tests, configuration, requirements and accepted ADRs. .\scripts\dev.ps1 test passed 31 fast tests. On 2026-12-01, .\scripts\dev.ps1 verify passed 31 fast tests and 17 PostgreSQL integration tests after Docker Desktop became available. Live provider calls and remote CI status were not checked.
- Unified catalog changes: .\scripts\dev.ps1 test passed 31 tests, and .\scripts\dev.ps1 verify passed 31 fast tests and 19 PostgreSQL integration tests. Coverage includes V4-to-V5 data and embedding preservation, rollback on code collision, both stock states, seed idempotence and access through the catalog repository. These changes have not been checked by remote CI.
- After merging origin/develop on 2026-12-02, .\scripts\dev.ps1 verify passed 54 fast tests and 26 PostgreSQL integration tests. It covers fresh V1–V6 migration, upgrade from develop V5, embedding and product preservation, and rollback on code collision. V5 from develop remains unchanged; the previously local-only catalog migration was renumbered V6. Remote CI was not checked.
- Router changes: .\scripts\dev.ps1 verify passed on 2026-12-02, including deterministic classifier, registry and PostgreSQL integration tests. No live provider or routing quality evaluation was run.
- Mock routing: .\scripts\dev.ps1 verify passed on 2026-12-02 after adding deterministic routing, controlled tests of both real agents and a simulated Stylist response. Gemini live testing is pending: no `GEMINI_API_KEY` was present in the checked process/user environment or local `.env`. See [local test instructions](docs/thu-nghiem-router.md).

## Next action

The owner requested an incremental plan for intent routing, persisted conversations and a measurements update API to support Fashion development. Local planning notes are in ignored `tasks/`; settle unresolved decisions when each slice starts. Begin with routing and registry compatibility with the existing agents. Reconcile the current vector-based Stylist with the earlier structured-filter decision together with the Fashion developer before changing Domain behavior. Keep the public catalog API contract compatible.

On branch `feat/intent-router` based on `origin/develop` at `446fbbd`, the initial synchronous router and deterministic mock routing are implemented. Evaluate live Gemini routing, including mixed requests, when credentials are available. Streaming, persistence, user identity and busy handling remain later work under the accepted ADR, not completed by routing alone.

For environments with previously seeded V2 products, reconcile seed identities and set confirmed or explicitly simulated stock before exposing those products; the loader stops on an ambiguous same-name/category match. Plan the separate upgrade for any local PostgreSQL 17 database with the former catalog V2.
