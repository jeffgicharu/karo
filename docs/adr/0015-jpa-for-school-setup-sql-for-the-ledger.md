# 15. JPA for school set-up, plain SQL for the ledger

- Status: accepted
- Date: 2026-12-10

## Context

The ledger service holds two kinds of data with very different needs.

- **School set-up**: classes, terms, fee items, fee structures, students and guardians. This is ordinary
  create-read-update data, edited through forms and imported from spreadsheets, and listed with filters
  and paging.
- **The books**: journal entries, balances, payments and allocations. These are append-only, concurrency
  matters, and every statement must be exactly the SQL we intend. Balances, for example, are updated
  atomically with `UPDATE ... RETURNING`, in a fixed lock order.

## Decision

- School set-up uses **Spring Data JPA with Hibernate**: entities in the `setup` package, repositories
  whose every query takes the school ID, and Specifications for list filters. Hibernate validates the
  mappings against the Flyway schema at start-up (`ddl-auto: validate`). Open-session-in-view is off.
- The books use **`JdbcClient` with hand-written SQL**, behind ports defined in the application layer. The
  accounting rules in `domain/accounting` have no framework dependencies at all.
- Both share one `DataSource` and one transaction manager, so a single transaction can create an invoice
  row through JPA and post its journal entry through SQL.
- Hibernate writes lazily, so a JPA insert that SQL later in the same transaction refers to (a new class
  that a student row points at, say) is saved with `saveAndFlush`.
- Repositories never offer a bare `findById`. Every lookup is `...AndSchoolId`, so forgetting the tenant
  is a compile error rather than a data leak.

## Alternatives considered

- **JPA everywhere.** Mapping the journal as entities invites dirty checking and lazy loading into the
  most sensitive code, and hides the exact SQL that runs against balances.
- **SQL everywhere.** Workable, but forms, partial updates and filtered paging over set-up data are
  exactly where JPA saves code without hiding anything that matters.
- **jOOQ.** Type-safe SQL is attractive for the ledger. Its code generation step, and the commercial
  licence for some features, are not worth it for a few dozen statements.

## Consequences

- Two persistence styles in one service. The boundary is by package and documented here.
- A student exists both as a JPA entity (`StudentProfile`, for set-up screens and imports) and as a
  read-only record (`Student`, used by matching). Both map the same table.
