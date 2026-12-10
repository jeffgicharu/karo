# 4. Service boundaries, with identity inside the gateway

- Status: accepted
- Date: 2026-12-10

## Context

Payments arrive in bursts at the start of each term, through three very different channels: M-Pesa
callbacks, bank statement files and a SOAP feed. Matching and bookkeeping must be strictly correct.
Parent messaging is slow, external and allowed to lag. These parts change at different rates, fail
in different ways and scale differently.

At the same time, production has a hard 4 GB memory budget, shared by the message broker, Redis,
every service and the demo simulator. Each Spring Boot JVM costs roughly 300–450 MB, so every
service has to earn its place.

## Decision

Four services, split by bounded context, plus a simulator process:

| Service | Owns | Why it is separate |
|---|---|---|
| `gateway` | Routing, rate limits, JWT checks, and **identity**: staff accounts, parent one-time-code sign-in, token issuing (Spring Authorization Server) | The single public entry point. Security concerns stay in one place. |
| `intake` | Daraja C2B callbacks, bank file imports, the bank SOAP adapter; turns each into one normalised payment event | Must accept bursts and never lose or double-count a notification, even when the ledger is slow or down. |
| `ledger` | Schools, students, fee structures, invoices, the double-entry ledger, matching and the review queue | The consistency core. Matching needs the student and balance data in the same transaction as the ledger entries. |
| `notify` | SMS and WhatsApp-style messages, receipts, statements, scheduled reminders | Talks to slow external providers and must never hold up bookkeeping. |
| `simulators` | A legacy bank (REST and SOAP) and the demo traffic generator | Not part of the product. Kept out of the services so production code never depends on it. |

**Identity lives in the gateway process**, as its own package with its own schema
(`karo_gateway`), rather than as a fifth service. Spring Cloud Gateway's servlet flavour (Server Web
MVC) and Spring Authorization Server both run on the servlet stack, so they share one JVM without
friction. That saves one JVM, about 350 MB of the 4 GB budget.

The gateway learns which phone numbers belong to guardians from ledger events and keeps its own copy.
It never reads the ledger's tables.

Matching stays inside `ledger`. A match changes balances, and both have to commit in one database
transaction. Splitting them would turn a local transaction into a distributed one, for no gain.

There is no separate reporting service. The dashboard and reports read from the ledger's own read
models, through GraphQL. If report queries ever start to hurt write performance, a reporting read
model fed by the same events is the next step.

## Alternatives considered

- **A separate `identity` service.** This is the cleanest separation, and the code is laid out so it
  can be split out later. Today it costs a JVM we cannot spare.
- **Keycloak.** Feature-complete, but heavy (600 MB or more). Phone one-time-code sign-in for parents
  would need a custom extension anyway.
- **One service per entity** (students, invoices, payments, matching...). That is a distributed
  monolith: every business operation would cross the network, and the budget does not allow it.
- **A modular monolith.** A reasonable choice for a team this size. We take on the operational cost
  of separate services because the term-start burst is a real reason to isolate intake, and because
  showing a working event-driven system is part of what Karo is for.

## Consequences

- The gateway is a more important process than a pure router: if it is down, nobody can sign in.
  It stays stateless apart from its database, so it can be restarted or replicated freely.
- The services agree on events, not on shared tables. Event contracts are versioned and covered by
  contract tests.
- If the budget grows, identity can move out of the gateway without changing any other service:
  the issuer URL and JWKS endpoint are configuration.
