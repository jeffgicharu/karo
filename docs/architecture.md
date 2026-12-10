# Architecture

Karo collects and reconciles school fees. It reads payment notifications from M-Pesa, bank statement files
and a bank's SOAP feed, matches each payment to a student, keeps a double-entry ledger per student, and
tells parents what arrived. It never holds or moves money.

This page describes the system as it runs today. The reasons behind each choice are in [the ADRs](adr/).

## The pieces

```mermaid
flowchart LR
    mpesa[Safaricom Daraja<br/>C2B callbacks] -->|HTTPS| nginx
    browser[Bursar, head teacher,<br/>parent browsers] -->|HTTPS| nginx
    nginx[Host nginx<br/>behind Cloudflare] --> gateway
    nginx --> web[web<br/>site and app]
    gateway -->|callbacks| intake
    gateway -->|JWT| ledger
    gateway -->|JWT| intake
    intake -->|SOAP poll| bank[Harambee Bank<br/>simulated]
    intake -->|outbox| kafka[(Kafka)]
    kafka --> ledger
    ledger -.->|guardian check| gateway
    gateway -->|SMS| notify
    gateway --- redis[(Redis<br/>sessions)]
    intake --- pg[(PostgreSQL<br/>schema per service)]
    ledger --- pg
    gateway --- pg
```

In words:

- Everything public arrives at the host's nginx, behind Cloudflare, on one hostname (ADR 8):
  - the product site and web app go to the `web` container;
  - anything under `/api/`, `/oauth2/` or `/.well-known/` goes to the `gateway`.
- The **gateway** is the only public entry point. It forwards Safaricom's callbacks to intake untouched. It
  signs people in, keeps their sessions in Redis, and for every other request it forwards, it attaches a
  short-lived signed token saying who the caller is (ADR 14).
- **Intake** turns every payment notification into one standard event. It handles M-Pesa C2B callbacks,
  uploaded bank statements (CSV and MT940), and the bank's SOAP feed, which it polls.
- Intake stores each payment once and announces it on **Kafka** through a transactional outbox (ADR 6).
- The **ledger** consumes those events. It works out which school the money belongs to from the account it
  was paid into, books it in a double-entry journal, and applies it to a student when it can.
- **Notify** sends SMS: sign-in codes, receipts, corrections and fee reminders, in English or Kiswahili,
  held for quiet hours (ADR 18).
- **Harambee Bank** is a simulated legacy bank with a SOAP statement feed (ADR 16). On the public demo it
  also plays the day's traffic: families paying by M-Pesa through intake's real callback, and deposits for
  the bank feed to collect. It is not part of the product.
- Each service has its own PostgreSQL schema and login, with no access to the others' (ADR 7).

## Services

| Service | Owns | Talks to |
|---|---|---|
| `gateway` | Routing, staff and parent sign-in, sessions, token signing keys | Redis; ledger and notify on its own behalf with a service token |
| `intake` | Received payments, statement imports, bank feed cursors | Kafka (produces), the ledger (account checks, with the caller's token), the bank's SOAP feed, Daraja |
| `ledger` | Schools, classes, terms, students, guardians, fees, invoices, the journal, payments and allocations | Kafka (consumes) |
| `notify` | SMS delivery | An SMS provider |
| `web` | The product site, the API reference and the web app (dashboard and parent portal) | Nothing; static files |
| `bank` (simulator) | A fictional bank's transactions, and the demo's daily traffic | Intake's C2B callback and the ledger's demo balances, on the private network |

## Following a payment

A parent pays school fees to the school's M-Pesa paybill:

1. Safaricom posts a C2B confirmation to `/api/intake/c2b/<secret>/confirm`.
2. The gateway forwards it to intake. Intake checks the secret, parses the notification and, in one database
   transaction, stores it (unless it has seen that M-Pesa transaction ID before) and writes a
   `PaymentReceived` event to its outbox. Safaricom gets "Accepted".
3. Intake's outbox relay publishes the event to the `payments.received.v1` topic.
4. The ledger consumes it. In one transaction it:
   - claims the event ID, so a redelivery does nothing;
   - finds the school that owns the paybill;
   - books a receipt (debit the paybill account, credit unapplied receipts);
   - if the reference is a student's admission number, books an allocation (debit unapplied receipts,
     credit the student) and records who decided and why.
5. The student's balance changes, and the parent portal and the bursar see it immediately.

Bank deposits follow the same path from step 2, starting from a statement upload or the bank feed instead
of a callback. The [walkthrough](WALKTHROUGH.md) follows this file by file.

## Who can do what

```mermaid
flowchart TB
    session[Browser session cookie] --> gateway
    gateway -->|mints 5-minute RS256 JWT<br/>role, school, phone| service[Service]
    service -->|validates signature,<br/>issuer, audience, expiry| decision{Allowed?}
    decision -->|role check| roles["Role check<br/>(@PreAuthorize)"]
    decision -->|tenant check| school["Every query scoped<br/>to the token's school"]
```

In words:

- The browser holds only an HttpOnly session cookie. The gateway turns the session into a JWT for each
  request it forwards, signed with a key that Spring Authorization Server publishes at `/oauth2/jwks`.
- Each service validates the token itself: signature, issuer, audience and expiry. It then checks the role
  and limits every query to the school named in the token.
- Parents' tokens carry their verified phone number instead of a school. They can see only children for
  whom that number is a guardian.

| Role | Can |
|---|---|
| Bursar | Manage students, fees, invoices and statement uploads for one school |
| School admin | Everything a bursar can, plus bursaries and collection accounts |
| Parent | See their own children's balances and statements, at any school |
| Platform admin | Operate the platform across schools |
| Service | Call internal endpoints (`/internal/**`), which the gateway answers with 404 from outside |

## Data

- **One database, one schema per service.** Roles are locked to their own schema, and a cross-schema query
  fails with "permission denied".
- **The journal is append-only.** Database triggers refuse updates and deletes, and refuse any entry whose
  debits and credits differ at commit. The only exception is the public demo school, which is rebuilt every
  night; even then, deletes need a transaction that has explicitly opted in.
- **Money is stored as integer cents** (`amount_minor`). Balances are debit-positive: a student balance above
  zero is owed, below zero is credit carried forward.
- **Payments clear the oldest fees first, and fees are overdue only after their due date** (ADR 21). A term's
  invoices are due on its first day, so next term's fees invoiced ahead are owed but not arrears.
- **Every time comes from one clock** (ADR 20), which lets the public demo be rebuilt each night by replaying
  a whole term through the ledger's own commands.

## Messaging

- Kafka 4 in KRaft mode, a single broker (ADR 5).
- Events carry their identity in headers (`karo-event-id`, `karo-event-type`, `karo-event-version`,
  `karo-occurred-at`); the value is the JSON payload (ADR 11).
- Producers write to a transactional outbox, and a relay publishes it. Consumers claim event IDs in the same
  transaction as their changes.
- Failing records are retried with backoff, then parked in `<topic>.dlt`. A replay endpoint sends them back
  once the cause is fixed ([runbook](runbooks/dead-letters.md)).

## Running it

Production is Docker Compose on a single shared server, with a 4 GB memory budget for all of Karo
([deployment](deployment.md), [capacity](runbooks/capacity.md)). GitHub Actions builds, tests and pushes images on every push to `main`.
It then deploys through an SSH key that can only run the deploy script, which rolls back automatically if
the new release does not become healthy (ADR 13).

The public demo school is rebuilt every night at 03:00 Nairobi time, and on release when its replayed story
changes (ADR 20). The figures on the [engineering page](https://karo.jeffgicharu.com/engineering/), including
the load test in [`load/`](../load/), are worked out from the repository when the site is built.
