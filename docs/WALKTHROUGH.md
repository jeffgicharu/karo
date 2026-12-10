# Karo walkthrough

A guided tour of Karo for the person who has to explain it: what happens to a payment, where the code is,
why it is built this way, and what interviewers tend to ask. Read it top to bottom once, then use the
headings to jump around.

File paths are relative to the repository root.

---

## 1. Karo in one minute

Parents pay school fees to the school's own M-Pesa paybill or bank account. Karo never touches the money.
It receives a notification for each payment, works out which student it is for, records it in a proper set
of books, and tells the parent.

There are four services, each a Spring Boot application with its own database schema:

- **gateway**: the only public entry point. It routes requests, and will also handle sign-in.
- **intake**: receives payment notifications and turns each into one standard "payment received" event.
- **ledger**: schools, students, the double-entry books, and matching payments to students.
- **notify**: SMS receipts and reminders to parents.

The services talk to each other through Kafka, never by reading each other's tables.

---

## 2. Following one M-Pesa payment, file by file

A parent pays KES 15,000 to paybill 600980 and types `MA-2023-0142` as the account number.

### Step 1: Safaricom calls Karo

Safaricom posts a JSON "confirmation" to
`https://karo.jeffgicharu.com/api/intake/c2b/<token>/confirm`.

- The server's nginx sends anything under `/api/` to the **gateway** on port 9100.
- The gateway's route table is in `services/gateway/src/main/resources/application.yaml`. Only
  `POST /api/intake/c2b/**` is routed to intake; the `/api/intake` prefix is stripped on the way. Nothing
  else on intake, including its health endpoints, is reachable from outside.

### Step 2: intake checks and parses it

`services/intake/src/main/java/com/jeffgicharu/karo/intake/adapter/in/mpesa/DarajaC2bController.java`

- It compares the `<token>` in the URL with the configured secret, in constant time. Wrong token: 404.
- It parses the body into `C2bNotification`, a record whose fields carry Daraja's own capitalised names.
- `C2bNotificationMapper` converts it into the channel-neutral `IncomingPayment`:
  - `"15000.00"` becomes 1,500,000 cents (`domain/Amounts.java`);
  - `TransTime` (Kenyan local time) becomes an `Instant`;
  - the phone number is normalised and hashed (`domain/PayerPhone.java`, explained in section 4).

### Step 3: intake stores it once and announces it, in one transaction

`application/PaymentIntake.java`, method `accept`:

1. `JdbcReceivedPayments.saveIfNew` inserts into `received_payment` with
   `ON CONFLICT ... DO NOTHING RETURNING id`. If Safaricom sends the same confirmation again, the unique
   key `(channel, collection_account, external_reference)` stops a second row and nothing is returned.
2. Only for a new payment, `OutboxPaymentEvents` writes a `PaymentReceived` event into the `outbox_event`
   table, **in the same database transaction**.
3. The transaction commits, and Safaricom gets `{"ResultCode":"0","ResultDesc":"Accepted"}`.

At this point the payment is safe in PostgreSQL even if Kafka is down.

### Step 4: the outbox relay publishes to Kafka

`libs/messaging/src/main/java/com/jeffgicharu/karo/messaging/OutboxRelay.java`

- A background thread polls `outbox_event` every 250 ms for unpublished rows, oldest first, using
  `FOR UPDATE SKIP LOCKED`.
- It sends each row to its topic (`payments.received.v1`) and waits for Kafka to acknowledge.
- Then it marks the rows published. Published rows are kept for seven days, then deleted.
- The event ID, type and version go in Kafka headers; the record value is just the JSON payload.

### Step 5: the ledger receives the event

`services/ledger/src/main/java/com/jeffgicharu/karo/ledger/adapter/in/kafka/PaymentReceivedListener.java`
reads the headers (`InboundEvent.from`), parses the payload and calls `PaymentReception.receive`.

`application/PaymentReception.java` does everything below in **one transaction**:

1. **Claim the event.** `ProcessedEvents.claim` inserts `(consumer, event_id)` into `processed_event`. If
   the row already exists, this event was handled before and the method returns.
2. **Find the school.** The paybill (`collection_account`) decides which school the money belongs to. An
   unknown paybill is stored as `UNROUTED` for the platform operator, and nothing is booked.
3. **Record the payment** in the ledger's own `payment` table, with its own unique key as a second guard.
4. **Book the receipt.** A journal entry: debit *M-Pesa paybill*, credit *Unapplied receipts*.
5. **Try to match.** `AccountReferences.normalise` turns `"ma 2023-0142"` into `MA20230142`; the student
   table has the same normalised key as a generated column. If a student matches:
6. **Allocate.** `PaymentAllocator.allocate` books a second entry, debit *Unapplied receipts* and credit
   the student's own account, and records who decided (`system:matching`), how (`EXACT_REFERENCE`), how
   sure (1.0) and why.

If no student matches, the money stays in *Unapplied receipts* and the payment shows as `UNMATCHED` in the
bursar's queue.

### Step 6: the parent is told

This is the notify service's job: it will consume a "payment allocated" event and send an SMS receipt
through Africa's Talking.

---

## 3. The books, in plain words

### Two entries per payment

1. **Receipt**: money arrived in the school's paybill, but isn't anyone's yet.
2. **Allocation**: that money now belongs to a particular student.

Why not one? Because matching can happen later, by a person, or across siblings. With two steps every
payment follows the same path. And the balance of *Unapplied receipts* is always exactly the money waiting
in the review queue.

### Balances

Every account's balance is stored "debit-positive".

- For an asset like *M-Pesa paybill*, positive means money is there.
- For a student's account, positive means fees are owed, and **negative means the family has paid
  ahead**. That is how overpayments carry forward to next term with no special code.

### Nothing is ever edited

- Two database triggers in `services/ledger/src/main/resources/db/migration/V1__schools_students_and_ledger.sql`:
  - `journal_entry_immutable` and `journal_line_immutable` refuse any UPDATE or DELETE;
  - `journal_line_balanced` is a *deferred constraint trigger*: when the transaction commits, it checks
    that every entry's debits equal its credits.
- The same rules are checked in Java first (`domain/accounting/JournalEntryDraft.java`), so mistakes
  fail early with a clear message. The database is the last line of defence, even against someone
  writing SQL by hand.
- A correction is a new entry that reverses the old one.

---

## 4. Idempotency: why a payment is never counted twice

Payments can be duplicated in several places. Each has its own guard:

| Where a duplicate can come from | What stops it |
|---|---|
| Safaricom retries a confirmation | Unique key on `received_payment` in intake |
| The outbox relay crashes after sending, before marking rows published | The event is re-sent with the **same event ID**; the ledger's `processed_event` row makes the second delivery a no-op |
| Kafka redelivers after a consumer restart or rebalance | Same as above |
| A bug announces one payment under two event IDs | Unique key on the ledger's `payment` table |

The rule behind all of these: **the guarantee comes from a database constraint inside the same transaction
as the change**, not from checking first and inserting second, which races.

### The phone number puzzle

Safaricom sometimes sends the payer's number in full, sometimes masked (`25470****149`), sometimes as a
SHA-256 hash. `PayerPhone.parse` keeps whatever is available. For full numbers it computes the same hash
itself. Later, matching by guardian phone works in all three cases: hash the guardian's number and compare
hashes, or compare the visible digits of a masked number.

---

## 5. The transactional outbox, explained

**The problem:** a service needs to save a change and publish an event about it. If it saves and then
crashes before publishing, the event is lost. If it publishes and then the save fails, the event describes
something that never happened. A database and Kafka cannot share one transaction.

**The solution:** write the event into an `outbox_event` table in the same transaction as the change. Either
both commit or neither does. A separate relay then reads committed events and publishes them.

**The cost:** delivery becomes "at least once". An event can be published twice, for example if the relay
crashes after Kafka accepted it but before marking it sent. That is why every consumer de-duplicates
(section 4).

**Why not Debezium (change data capture)?** It reads the database log instead of polling. But it needs a
Kafka Connect cluster, more memory than Karo's whole budget allows for it. Polling every 250 ms is cheap at
this volume.

The code is in `libs/messaging`: `Outbox`, `OutboxRelay`, `ProcessedEvents`, `InboundEvent`, `DeadLetters`.

---

## 6. Tenant isolation: how schools are kept apart

Two layers:

1. **Between services**, each has its own PostgreSQL schema and login. The intake login cannot even read the
   ledger's tables. Local development creates the same roles
   (`infra/compose/postgres/init/01-roles-and-schemas.sql`), so a mistake fails on a laptop first.
2. **Between schools**, every ledger table has `school_id` and every query filters on it.
   - `JdbcJournal.post` updates a balance only `where id = :accountId and school_id = :schoolId`, so a
     line pointing at another school's account fails.
   - `PaymentAllocator` looks up both the payment and the student within the requesting school.
   - The test `refusesToApplyOneSchoolsMoneyToAnotherSchoolsStudent` tries to cross the line both ways.

---

## 7. Signing in, and how services know who is calling

### Staff

1. The web app calls `POST /api/session/login` with email and password
   (`services/gateway/.../identity/SessionController.java`).
2. The gateway checks the password against a bcrypt hash. It compares against a dummy hash when the email is
   unknown, so both cases take the same time and give the same message.
3. On success it creates a session, stored in **Redis**, and sends back an `HttpOnly`, `Secure`,
   `SameSite=Lax` cookie. JavaScript can never read it, and no token ever reaches the browser.
4. `SignInThrottle` counts failures per account and per address in Redis. After 5 failures the account is
   locked for 15 minutes, even with the right password.

### Parents

1. `POST /api/session/otp` with a phone number. `ParentSignIn` asks the ledger whether the number belongs to
   a guardian; the call uses the gateway's own service token.
2. If it does, a 6-digit code is generated, stored in Redis as a hash for 5 minutes, and sent by SMS through
   notify.
3. **The answer is the same whether or not the number is registered**, so nobody can use the form to find
   out whose number is on file.
4. `POST /api/session/otp/verify` checks the code. There are 5 guesses per code and 3 codes per number per
   15 minutes. A correct code works once.

### Every forwarded request

`routing/ForwardIdentity.java` runs on each request the gateway forwards:

- it removes the cookie and any `Authorization` header the browser sent;
- it adds a fresh JWT, signed by the gateway, valid for 5 minutes, naming the user, role, school (for
  staff) or verified phone (for parents).

Each service validates that token itself (`libs/service-security`), checking signature, issuer, audience
and expiry, then checks roles with `@PreAuthorize`. Every query takes the school from the token, never from
the URL.

**Why not keep tokens in the browser?** Any cross-site scripting bug could then steal them. With a session
cookie at the edge and tokens only inside the private network, there is nothing in the browser to steal.
ADR 14 has the details.

---

## 8. Bank statements and the bank feed

### Uploads

`services/intake/.../application/StatementImport.java`

1. A bursar uploads a CSV or MT940 file and picks the account it is for.
2. Intake asks the ledger for the school's accounts, **forwarding the bursar's own token**. The ledger
   answers only for the school in that token, so nobody can claim another school's account.
3. The file's SHA-256 fingerprint is checked: the same file twice is refused, with the date it was
   imported.
4. Credits become payments through the same `PaymentIntake.accept` as M-Pesa. A line seen in an earlier,
   overlapping statement is recognised by its bank reference and skipped.

The parsers are in `domain/statement/`:

- **CSV**: banks name their columns differently, so each column is found by any of its common names.
- **MT940**: the SWIFT format. `:61:` lines hold the amount, the depositor's reference and the bank's
  reference; `:86:` holds the narrative, which can run over several lines.

### The SOAP feed

Many Kenyan banks still offer corporate statements as SOAP services. `simulators/bank` plays one
(Harambee Bank, fictional), and intake polls it:

- The bank publishes an XML schema. Intake keeps its own copy and generates Java classes from it at build
  time.
- `GetTransactions(account, afterSequence)` returns newer transactions. Intake saves the last sequence it
  saw, **after** recording the payments, so a crash means re-reading, never skipping. Re-read transactions
  are ignored by their bank transaction ID.

---

## 9. When something fails: dead letters

If the ledger cannot process an event, it retries 5 times with growing pauses. Then the event is parked in
`payments.received.v1.dlt` with the error in its headers, and the ledger moves on to the next one. Nothing
is lost, and nothing is applied twice.

Once the cause is fixed, `libs/messaging/.../DeadLetterReplay.java` (an internal actuator endpoint) sends
the parked events back. Replaying twice sends nothing twice, and consumers skip anything that already
succeeded. The runbook is `docs/runbooks/dead-letters.md`.

---

## 10. Why each big decision was made

The full reasoning is in `docs/adr/`. The short versions:

| Decision | Why | Main alternative |
|---|---|---|
| Kafka (ADR 5) | Term-start bursts; replay; the stack employers use | RabbitMQ: lighter, but no replay |
| Outbox + idempotent consumers (ADR 6) | No lost or doubled payments, without distributed transactions | Publish after commit: loses events on crash |
| Schema per service (ADR 7) | Isolation enforced by PostgreSQL, one server to run | Database per service: more overhead, no gain |
| Identity inside the gateway (ADR 4) | Saves a JVM in a 4 GB budget | A separate identity service or Keycloak |
| Two-step receipts (ADR 10) | One path for automatic and manual matching; visible unapplied total | Post straight to the student |
| Spring Boot 4.2, not 3.x (ADR 2) | 3.x was leaving support; 4.2 pairs with Spring Cloud 2026.0 | Boot 3.5 |
| Validation always accepts (ADR 9) | Never bounce a parent's fees over a typo | Reject unknown accounts |
| Sessions at the edge, JWTs inside (ADR 14) | No tokens in the browser; services still check who is calling | Tokens in the browser |
| JPA for set-up, SQL for the books (ADR 15) | Forms and filters suit JPA; balances need exact SQL | One style everywhere |
| SOAP feed polled with a cursor (ADR 16) | What Kenyan banks actually offer; crash-safe | REST, or push |

---

## 11. Questions you will be asked

**"What happens if Kafka goes down during the term-start rush?"**
Intake keeps accepting payments: they are committed to PostgreSQL with their outbox rows. The relay retries
until Kafka is back, then publishes the backlog in order. Nothing is lost, and the ledger catches up. Kafka's
health is reported, but it is deliberately not part of intake's readiness check, so the platform does not
take intake out of service.

**"How do you know a payment isn't counted twice?"**
Walk through the table in section 4. The key phrase: a unique constraint in the same transaction as the
change.

**"Why not just use one database transaction across services?"**
Distributed transactions (two-phase commit) are slow, fragile, and not supported by Kafka. The outbox gives
the same end result, every change announced exactly as it happened, with plain local transactions.

**"Why microservices at all for a product this size?"**
An honest answer: a modular monolith would work for many schools. Intake is separated because it has to
absorb bursts and keep working while the ledger is slow or down. The rest follows the business domains.
Karo also exists to show this architecture working. ADR 4 records the trade-off.

**"Your ledger stores balances. Isn't that denormalised?"**
Yes, on purpose. Balances are updated in the same transaction as the journal lines, and each line also
stores the balance after it, so statements need no running-total query. The journal remains the source of
truth; a balance can always be recomputed from it.

**"How do you stop two payments to the same student deadlocking?"**
`JournalEntryDraft` sorts lines by account ID, so every transaction locks balance rows in the same order.

**"How do you stop one school seeing another school's data?"**
Two layers. Each service has its own database login that cannot touch other services' tables. Inside the
ledger, every table has `school_id` and every query takes it from the caller's signed token. The
repositories don't even offer a bare `findById`, so forgetting the school doesn't compile. Tests try to
cross the line and expect a 404.

**"What stops someone enumerating parents' phone numbers through the sign-in form?"**
The response is identical for registered and unregistered numbers, and requests are rate-limited per number
and per address. A code is only sent to a real guardian's phone.

**"Why is M-Pesa validation set to always accept?"**
Rejecting sends the parent's money back over a typo. Karo's job is to deal with messy references, so it
accepts and matches afterwards.
