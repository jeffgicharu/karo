# 20. One clock, and a demo built by replaying its history

- Status: accepted
- Date: 2026-12-10

## Context

The public demo has to look like a school in the middle of a real year: a finished term with families who
paid in instalments, some late, a few mistakes put right, and the next term's fees starting to come in. It
is rebuilt every night, so visitors always find it as described, and it must stay believable whatever the
date.

Seeding rows directly would be quick, but the demo would then show data the product never produced: an
audit log with no entries, journal entries without the matching allocations, receipts without numbers. Any
change to how the ledger books money would need the seed rewritten to match, and drift between the two would
go unnoticed.

The ledger also took "now" from several places: database defaults, `Instant.now()` and an injected `Clock`.
Nothing could run a command as of a past date.

## Decision

- **One clock.** Every place the ledger records a time (journal entries, invoices, payments, allocations,
  decisions, credits, suggestions, audit entries) takes it from a single `KaroClock`. Outside a replay it is
  the system clock. `KaroClock.at(moment, work)` runs work as of a past moment on the current thread only.
- **The demo is replayed, not seeded.** `DemoHistory` writes the last finished term, and the next one up to
  yesterday, as dated steps: Grace Wambui (head teacher) enrols the students and sets the fees; Peter Otieno
  (bursar) invoices, charges a trip, grants bursaries, sends reminders, places what the rules could not and
  records refunds; families pay through the same intake path a real payment takes. Each step runs as of its
  date, signed in as the person who would have done it, through the application's own commands. The demo's
  audit log, receipts and statements are therefore what the product would have produced.
- **The story is fixed.** A fixed seed makes every rebuild identical for a given calendar, so payment IDs are
  stable and links into the demo keep working from day to day. The families live in a shared library that the
  traffic simulator reads as well, so both always agree on who goes to the school.
- **Replayed history is not announced.** While a replay runs, account events (receipts, corrections,
  reminders) are not written to the outbox. Families are told about what happens now, not last term.
- **A version decides when to rebuild.** The demo records the version of the replay that built it. A release
  that changes the replay raises the version, and the ledger rebuilds the demo when it starts; otherwise the
  rebuild happens at 03:00 Nairobi time.

## Alternatives considered

- **SQL seed files.** Fast and simple, but they bypass the code being demonstrated, and every change to the
  ledger's bookkeeping would need a matching change to the seed.
- **Replaying through the public API.** Closest to real use, but it would need staff credentials inside the
  ledger and take minutes rather than seconds.
- **A clock that changes for the whole application.** Simpler to wire, but a request served during the
  nightly rebuild would see last term's date.

## Consequences

- Every new place that records a time must use the injected clock. A database default would put today's date
  on replayed history.
- The rebuild takes a few seconds and runs about two hundred steps. It grows with the story; if the story grows
  long, replaying in batches inside fewer transactions would be the next step.
- Today's activity comes from the traffic simulator (ADR 22), which pays through intake's real callback and the
  bank feed and is not part of the replay.
