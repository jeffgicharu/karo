# 22. Demo traffic through the real intake, paced like a school

- Status: accepted
- Date: 2026-12-10

## Context

The public demo should show money moving: new payments on the overview, receipts going out, and work in the
bursar's queue. The replayed history (ADR 20) ends yesterday, so today needs something that pays as families
would, without calling Safaricom and without making the demo unbelievable. A first version paid random
families random amounts about eight times an hour; a reviewer pointed out that this was a hundred payments a
day for a 48-student school, which would clear most balances and flood the queue by evening.

## Decision

- **Through the real paths.** The bank simulator posts C2B validation and confirmation callbacks to intake
  exactly as Safaricom does (hashed payer numbers, ten-character codes, references typed the way parents type
  them), re-sends the odd confirmation as Safaricom sometimes does, and makes deposits for intake's bank feed
  to collect. Nothing calls Safaricom.
- **Paced like a school.** About fourteen payments on an ordinary school day, twice that in the days around a
  term start when fees fall due, half again more in the run-up and the first fortnight, fewer over the
  holidays and at weekends, and within a day more before work, at lunch and in the evening.
- **Paid from what families owe.** The simulator reads balances from the ledger, picks a family who still owes
  with odds in proportion to what they owe, and pays an instalment of a quarter to three fifths of the balance
  most of the time, the balance exactly about a quarter of the time, and a little over now and then. A family
  that is clear is not picked again. If the ledger cannot be reached, nobody is paid for.
- **A feed that cannot be reached from outside.** The balances come from a ledger endpoint that exists only in
  the demo and only when the deployment switches it on, answers only direct calls from the private network
  (no proxy headers), and returns admission numbers, guardian phone hashes and balances, nothing more. The
  gateway answers 404 for every internal path, signed in or not, and tests check both over real HTTP.

## Alternatives considered

- **Replaying today too.** Simple, but the demo would be identical every visit, and nothing would exercise the
  real callback path in production.
- **Calling Daraja's sandbox simulate API on a timer.** The sandbox is meant for manual testing, and the
  paybill's registered URLs are shared; scheduled calls would be a poor use of it.
- **A public endpoint for visitors to make payments.** Fun, but a new public surface to rate-limit and abuse-
  proof, for little more than the background traffic already shows.

## Consequences

- The demo's queue gains a few payments a day, from strangers, bank narratives without an admission number and
  "fees" typed from a phone shared by siblings, and the nightly rebuild clears them.
- The simulator and the ledger read the same family list from a shared library, so they cannot disagree about
  who attends the school.
