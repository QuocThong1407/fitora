# ADR 0001 — Modular monolith foundation

- Status: Accepted for the initial foundation.
- Date: 2026-10-27.
- Context: two developers, one Spring Boot backend and one PostgreSQL deployment.
  Agent extensibility must be demonstrable without operating multiple services.

## Decision

Use one Maven reactor with four modules and one executable Spring Boot JAR.
Keep the existing namespace `vn.fitora`.

```text
fashion        -> core-ai
infrastructure -> core-ai, fashion
bootstrap      -> core-ai, fashion, infrastructure
```

- Core: plain Java contracts, Agent runtime, execution policy, conversation/run
  models and persistence ports. No Spring, JPA or provider SDK types.
- Fashion: plain Java domain, catalog services/repository ports, Agent definitions
  and tool implementations. Depends only on core and Java.
- Infrastructure: provider adapters, JPA mappings/repositories and database migrations.
- Bootstrap: application entry point, HTTP controllers/DTOs, security, configuration
  and explicit wiring of plain Java services.

Create subpackages such as domain/application/port/adapter only when code needs them.
Do not introduce empty interfaces or business entities merely to fill folders.
Core and fashion currently have package documentation only; architecture rules
explicitly permit empty selections for those packages until implementations exist.
The architecture test also verifies imports are working and checks application
package placement. Maven dependencies and ArchUnit checks complement each other.

All tables live in one database. The initial Flyway migration creates `agent`
and `fashion` schemas. Flyway history stays in `public`; tables are added in later
feature migrations. Map each JPA entity to its owning schema explicitly.
Other modules access data through contracts, not through another module's repository.

## Consequences

- Build dependencies enforce the direction between modules.
- Business/core code remains independent from storage and AI frameworks.
- Wiring and mapping require some extra code compared with a single package.
- This foundation is not evidence of large-scale performance.
- Extracting services later still requires API, consistency and operational changes.

## Deferred

Agent implementation, Spring AI/provider credentials, JWT, catalog APIs, OpenAPI,
RabbitMQ, pgvector, Redis, streaming and dynamic plugin loading.

Streaming was deferred in the foundation. [ADR 0002](0002-streaming-turns-and-single-instance-mvp.md) adds it to the MVP.
Health is public; all other HTTP endpoints are denied until authorization is implemented.
