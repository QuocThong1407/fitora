---
name: fitora-postgres-persistence
description: Design or change FITORA PostgreSQL queries, persistence adapters, transaction boundaries, or Flyway migrations. Use when database semantics or an upgrade of existing data matters.
---

# FITORA PostgreSQL Persistence

Read [AGENTS.md](../../../AGENTS.md) and the data and consistency rules in [ARCHITECTURE.md](../../../docs/ARCHITECTURE.md). Inspect the relevant port, adapter, and applied migration history before changing the schema.

- **Ownership and mapping.** Keep the persistence port with its consumer. Put SQL, JPA entities, queries, and mappings in Infrastructure. Map the schema explicitly. Agent data belongs in `agent` and catalog data in `fashion`. Access another module's data through its contract.
- **Migration.** Keep applied Flyway scripts intact and add a versioned migration. Consider existing rows, backfill, and when constraints can be enforced. Derive indexes from the real filter, join, or ordering path. Explain upgrade compatibility and recovery where the change affects deployed data.
- **Transactions.** Keep database work short and avoid holding a connection or transaction while waiting on an LLM or other remote work. For admitted Agent turns, preserve the accepted turn and initial run consistently, preserve V14 instance generation fencing and conversation advisory locks (`InstanceIdentityGuard`), and apply `SET LOCAL` statement/lock timeouts where run persistence requires them. Finalize the terminal state and any completed assistant response together before announcing success.
- **Queries.** Use bound parameters or safe repository APIs. Test the actual query contract, including relevant boundary values, ordering, pagination, or rollback. Verify schema changes on fresh PostgreSQL and check the upgrade path with representative existing data when it changes behavior.

Follow the verification commands in AGENTS.md. Use PostgreSQL Testcontainers when database semantics matter. Report the migration or query impact and the results actually verified. Keep destructive operations outside verification unless explicitly authorized.
