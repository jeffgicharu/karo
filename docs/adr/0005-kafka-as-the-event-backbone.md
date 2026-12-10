# 5. Kafka as the event backbone

- Status: accepted
- Date: 2026-12-10

## Context

At the start of a term, thousands of payment notifications arrive within hours. None may be lost and
none may be counted twice. Intake must keep accepting while the ledger works through a backlog, and
we need to be able to replay events, for example after fixing a matching bug or rebuilding a read
model.

Production runs a single server with a 4 GB budget for all of Karo, so the broker's memory matters.

## Decision

- **Apache Kafka 4.4 in KRaft mode** (no ZooKeeper): a single combined broker and controller in
  production, accessed through Spring Kafka.
- Production uses the official JVM image `apache/kafka` with an explicit small heap
  (`-Xms256m -Xmx384m`), a container memory limit, and topic retention sized for the demo.
- Local development and Testcontainers use `apache/kafka-native`, the GraalVM build of the same
  broker version. It starts in about a second and idles at around 150 MB, which matters on a
  laptop. Apache describes the native image as intended for development and testing, which is why
  production keeps the JVM image.
- Topics are created explicitly (auto-creation is off). They are keyed by school and payment
  reference, so events for one student account stay in order within a partition.
- Failed messages go to dead-letter topics after bounded retries. A replay tool moves them back once
  the cause is fixed.

Actual memory use is measured on the production server and recorded in
`docs/runbooks/capacity.md`. If Kafka and the services do not fit in the budget, the fallback is
RabbitMQ (see below), recorded as a new decision.

## Alternatives considered

- **RabbitMQ.** Lighter (around 100–150 MB) and simpler to operate. But it is a queue, not a log:
  replaying history or rebuilding a read model needs extra design (streams, or re-publishing). Kafka
  is also what the target employers run.
- **Redpanda.** Kafka-compatible and efficient, but its memory floor is no lower in practice, and the
  point is to run real Kafka.
- **Postgres as a queue** (`SKIP LOCKED`). Fine for small systems, and already partly used by the
  outbox. It gives no fan-out to independent consumers and no retention-based replay.

## Consequences

- A single broker has no replication. If the broker is lost, events that have not been consumed yet
  are recovered from the transactional outboxes, which keep published events for a retention window.
  We accept this for a single-server deployment; the Helm chart shows a replicated setup.
- Local and production broker builds differ (native versus JVM). They run the same Kafka version
  with the same configuration, and CI integration tests run against the native image.
- Topic configuration is code, reviewed with the services that own the topics.
