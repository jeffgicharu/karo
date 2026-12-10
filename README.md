# Karo

Karo collects and reconciles school fees for Kenyan schools.

At the start of every term, parents pay fees for thousands of students within a few days, through
M-Pesa paybill and bank deposits. The references are often wrong or missing: a sibling's admission
number, a parent's phone number, or just "FEES". Bursars then spend weeks matching payments to
students by hand, parents cannot see an up-to-date balance, and disputes are common.

Karo receives every payment notification as it happens: M-Pesa C2B confirmations, bank statement
files, and legacy bank SOAP feeds. It matches each payment to the right student, explains why, and
asks a person only when it is unsure. It keeps a double-entry ledger per student, and sends parents
receipts and balances by SMS. Money never passes through Karo: parents pay the school's own paybill
or bank account, and Karo only reads the notifications.

"Karo" is Swahili for school fees.

## Architecture

Karo is a set of Spring Boot services that talk through Kafka:

| Service | Responsibility |
|---|---|
| `gateway` | Public entry point: routing, rate limits, sign-in and token issuing |
| `intake` | M-Pesa callbacks, bank statement imports and the bank SOAP feed, turned into payment events |
| `ledger` | Schools, students, fees, invoices, the double-entry ledger and payment matching |
| `notify` | SMS receipts, balance statements and scheduled fee reminders |

Each service owns its own PostgreSQL schema and publishes events through a transactional outbox.
Consumers are idempotent, so a payment is never lost and never counted twice, even when M-Pesa
retries a callback or the same bank file is uploaded twice.

The reasoning behind each major choice is recorded in [`docs/adr`](docs/adr).

## Matching

Explainable rules score each payment against the school's students: admission numbers, guardians' phones
and names, students' names, the amount owed. A payment is applied on its own only when the rules are sure
about a single student. Everything else waits in the bursar's review queue with ranked suggestions and the
reasons for each.

For payments the rules cannot place at all, an optional assistant built on Claude adds one more
suggestion: it reads nicknames, misspellings and Swahili the way a bursar would. It never applies a payment,
never receives a phone number, and stops at a hard monthly budget. Both the rules and the assistant are
measured on a labelled evaluation set; results are in [`docs/evaluation`](docs/evaluation) and the design
in [ADR 17](docs/adr/0017-ai-assisted-matching.md).

## Dashboard and parent portal

A web app under `/app/` gives bursars and head teachers the day's collections, the term's progress by class,
the review queue, arrears with SMS reminders, reports, exports and an audit log. Parents sign in with a code
sent to their phone and see each child's balance, how to pay, statements and PDF receipts. Every screen is
checked for keyboard use, screen readers, 200% text and contrast in both themes; see
[`docs/accessibility.md`](docs/accessibility.md).

## Live demo

[karo.jeffgicharu.com](https://karo.jeffgicharu.com) runs a demo school, Mwangaza Academy, with one-click
sign-in as its bursar, head teacher or a parent. Its history is the last finished term replayed through the
ledger's own commands, rebuilt every night, and during the day a simulator pays as its families would through
the real M-Pesa callback and bank feed. Every school, student and payment in it is invented. The site also
has the [API reference](https://karo.jeffgicharu.com/developers/), a
[GraphQL explorer](https://karo.jeffgicharu.com/developers/graphql/), the
[architecture](https://karo.jeffgicharu.com/architecture/) and the
[engineering figures](https://karo.jeffgicharu.com/engineering/), including a load test. How production runs, as a
model, is in [`docs/deployment.md`](docs/deployment.md).

## Running it locally

You need Docker and a JDK (17 or later) to run Gradle. The build downloads Java 21 if you don't
have it.

```bash
# Start Postgres, Kafka and Redis (about 1 GB of memory)
docker compose -f infra/compose/compose.yaml up -d --wait

# Build everything and run the tests
./gradlew build

# Run a service
./gradlew :services:ledger:bootRun
```

Stop the dependencies when you are done:

```bash
docker compose -f infra/compose/compose.yaml down
```

## Tech stack

Java 21, Spring Boot 4.2, Spring Cloud Gateway, Spring Kafka, Apache Kafka 4 (KRaft), PostgreSQL 17,
Flyway, Redis, Spring Web Services, the Anthropic Java SDK, Testcontainers, Gradle (Kotlin DSL), Docker and
GitHub Actions.
