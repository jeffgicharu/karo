# 7. One PostgreSQL database, one schema per service

- Status: accepted
- Date: 2026-12-10

## Context

Each service must own its data. No service may read or write another's tables, or the services stop
being independent. Production has one PostgreSQL 17 server on the host, shared with other projects,
and memory is tight.

## Decision

- One database, `karo`, with one schema per service: `karo_gateway`, `karo_intake`, `karo_ledger`
  and `karo_notify`.
- Each service connects with its own login role, which owns its schema and has no privileges
  anywhere else. Access to `public` is revoked. The role's default `search_path` (`"$user"`) points
  at its own schema, so SQL needs no schema prefixes.
- Each service runs its own Flyway migrations, against its own schema only.
- Local development and Testcontainers create the same roles and schemas, so an accidental
  cross-schema query fails in tests before it can reach production.

## Alternatives considered

- **One database per service.** Even stronger isolation, but more connection overhead, more backup
  units and more server-side setup, for no real gain once the roles are locked down.
- **One Postgres server per service.** Each idle Postgres costs memory, and there is only one host.
- **A shared schema with table prefixes.** Isolation would depend on discipline, not on
  permissions.

## Consequences

- Isolation is enforced by the database, not by convention. A cross-schema query fails with
  "permission denied".
- Reporting across services has to go through events or APIs, never SQL joins. That is by design.
- One backup of `karo` captures every service at a consistent point in time.
