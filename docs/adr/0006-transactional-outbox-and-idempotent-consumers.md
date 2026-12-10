# 6. Transactional outbox and idempotent consumers

- Status: accepted
- Date: 2026-12-10

## Context

When intake records a payment, two things must happen: the row is saved, and an event is published.
If the service crashes between the two, we either lose the event (the money never reaches the
ledger) or publish an event for a payment that was never saved. Kafka transactions cannot include a
Postgres commit, so there is no atomic "save and publish".

Delivery in the other direction is at-least-once. Kafka redelivers after a crash or a rebalance, and
M-Pesa itself retries callbacks it thinks failed. The same payment will arrive more than once.

## Decision

**Outbox on the producer side.** A service writes its state change and an `outbox` row in the same
local database transaction. A relay in the same service reads unpublished outbox rows in order,
publishes them to Kafka with idempotent producers (`enable.idempotence=true`, `acks=all`), and marks
them published. Published rows are kept for a retention window so events can be re-sent if the
broker loses data. Then they are deleted.

**Idempotency on the consumer side**, at two levels:

1. **Natural keys at the edge.**
   - An M-Pesa payment is unique by its transaction ID.
   - A bank line is unique by account, value date, amount and bank reference. A statement file is
     also fingerprinted, so the same file cannot be imported twice.
   - Intake enforces this with unique constraints, so a retried callback or a re-uploaded file
     changes nothing.
2. **Processed-event records in each consumer.** Every event carries a stable event ID. A consumer
   records the IDs it has handled in a table, in the same transaction as its own changes. A
   redelivered event finds its ID already there and is acknowledged without being applied again.

Redis is used for the short-lived parts of this: request de-duplication at the gateway, and locks
for scheduled jobs. It is never the only guard against counting a payment twice. The database
constraint is the guarantee.

## Alternatives considered

- **Publishing straight to Kafka after the commit.** Simple, but the crash window loses events, and
  under load that happens.
- **Change data capture (Debezium) instead of a polling relay.** No polling, but a Kafka Connect
  cluster costs well over 500 MB of memory. A polling relay with a short interval is fine at our
  volume.
- **Exactly-once Kafka transactions end to end.** These only cover Kafka-to-Kafka flows. Every
  consumer here writes to Postgres, so consumer-side idempotency is needed anyway.

## Consequences

- Every event has an ID, a type, a version, a time and the tenant (school) it belongs to.
- Events may arrive late, but never get lost or applied twice. Consumers must not assume they see
  events immediately.
- The outbox relay adds a little latency, tens of milliseconds at the polling interval we use.
- The term-start load test checks these guarantees directly: zero duplicates and zero losses after
  replaying the same notifications many times.
