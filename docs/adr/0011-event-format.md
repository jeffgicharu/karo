# 11. Event format: identity in headers, payload as JSON

- Status: accepted
- Date: 2026-12-10

## Context

Services exchange events over Kafka. Consumers must de-duplicate by event ID and route by type and
version. Producers and consumers are deployed independently, so the format has to tolerate change.

## Decision

- **The record value is the payload alone**, as JSON: a plain Java record in the shared `libs/events`
  module, for example `PaymentReceived`.
- **Identity and type metadata travel in record headers**: `karo-event-id`, `karo-event-type`,
  `karo-event-version` and `karo-occurred-at`. A consumer can claim or skip an event without parsing the
  body.
- **Topics are named for the stream and versioned**, for example `payments.received.v1`. A breaking change
  creates a new topic, so old and new consumers can run side by side during a deploy. Additive changes
  (new optional fields) stay on the same topic; consumers ignore unknown fields.
- **Keys are chosen for ordering where it matters.** Payment events are keyed by collection account and
  provider reference, so events about one payment stay in order on one partition.
- A record with missing or invalid headers, or a payload that does not parse, can never succeed. It goes
  straight to the dead-letter topic, without retries.

## Alternatives considered

- **Avro or Protobuf with a schema registry.** Stronger compatibility checks, but a registry is another
  JVM in a 4 GB budget. The shared records plus contract tests give most of the safety at this team size.
- **CloudEvents envelopes in the value.** A standard, but it duplicates what Kafka headers already give,
  and every consumer would parse the envelope to de-duplicate.

## Consequences

- The shared `libs/events` module couples producers and consumers at compile time. It holds only
  records and topic names, no behaviour, and changes to it are reviewed as API changes.
- Tools that look only at values (console consumers, some UIs) do not show the event type unless headers
  are displayed.
