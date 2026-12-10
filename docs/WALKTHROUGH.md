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
5. **Try to match.** `review/PaymentMatching.java` scores the payment against the school's students
   (section 9 explains how). If the rules are sure about exactly one student:
6. **Allocate.** `PaymentAllocator.allocate` books a second entry, debit *Unapplied receipts* and credit
   the student's own account, and records who decided (`system:matching`), how (`EXACT_REFERENCE` or
   `RULE`), how sure, and why.

If the rules are not sure, the money stays in *Unapplied receipts*, the ranked suggestions are saved, and
the payment shows as `UNMATCHED` in the bursar's review queue.

### Step 6: the parent is told

When money is applied to a student, `PaymentAllocator` gives it the school's next receipt number and, in the
same transaction, writes a `PaymentAllocated` event to the outbox
(`adapter/out/messaging/OutboxAccountEvents.java`). The event carries everything a text message needs,
including the guardians' names, phones and languages.

The notify service turns it into one text message per guardian. Section 10 follows that part.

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

## 9. Matching messy payments, and the AI assistant

Parents type whatever they like in the account box: `"ma 2023-0142"`, `"fees"`, `"brian grade 5"`,
`"shiku"`. Matching happens in three layers, and only the first ever moves money on its own.

### Layer 1: the rules

`domain/matching/MatchingEngine.java` is plain Java with no database, so it is easy to test. For each
candidate student it collects pieces of evidence, each with a weight, listed in `Evidence.java`. Some
examples:

- the reference is the admission number: 1.0;
- the payment came from a guardian's phone: 0.8;
- the student's full name is in the reference: 0.75;
- the payer's name matches a guardian's: 0.35;
- the amount is exactly what the student owes: 0.3.

The weights are combined as probabilities ("noisy-OR"): two 60% signals make 84%, not 120%. Each piece of
evidence is kept as a sentence, so the bursar sees *why* a student was suggested.

A payment is applied automatically only when three things are all true: it is for one student (never a
split between siblings), the confidence is at least 0.9, and the best suggestion leads the next one by at
least 0.2. The thresholds are settings (`MatchingProperties`).

### Layer 2: the review queue

Everything else waits in the queue (`review/ReviewQueue.java`) with up to five ranked suggestions. The
bursar can accept one, split the payment between siblings, choose another student, ask for a refund, or
dismiss a wrong suggestion. Every decision is recorded with who made it and why. A mistake is fixed by a
reversing entry, never by editing (section 3).

### Layer 3: the AI assistant

For payments the rules could not place at all, `ledger/ai/AiSuggestionWorker.java` asks Claude, in the
background, a few payments at a time. Its answer becomes one more suggestion in the queue, marked as the
AI's, with a one- or two-sentence explanation. **It never applies anything.** A bursar who accepts it is
recorded as deciding `AI_ASSISTED`.

What the model is sent, in `SuggestionPrompt.java`: the payment's reference, narrative, payer name and
amount, and for each candidate the admission number, name, class, balance and guardians' names. It is never
sent a phone number: Karo works out locally whether the payer's phone belongs to a guardian, and the model
sees only that yes or no. Candidates are called S1, S2 and so on.

What comes back, in `ClaudeSuggester.java`: a fixed JSON shape (structured outputs), checked before it is
used. Each code must be a real candidate, no student may appear twice, and the shares must fit inside the
payment. Anything else is thrown away and recorded as invalid. Confidence is capped at 0.95.

The money guards, in `AiSpend.java` and the worker:

- off unless switched on and given a key for Karo's own Anthropic workspace;
- a hard monthly budget of US$4, counted from the token usage of every call (the workspace itself stops at
  US$5, so Karo stops first);
- at most 20 calls an hour;
- one call per payment, with one retry after six hours if the call failed;
- a payment identical to a recent one (same school, reference, phone and amount) reuses the earlier answer
  for free.

### How well it works

`services/ledger/src/test/resources/matching-eval/` holds a synthetic school and 36 messy payments, each
labelled with the students it is really for. For some the right answer is "nobody: leave it to the bursar".

- The rules are measured on every build (`RulesEvaluationTest`). The rule that must never break: nothing is
  applied automatically to the wrong student. Today the rules' top suggestion is right for 29 of 36.
- The assistant is measured by hand or once a month in GitHub Actions (`./gradlew :services:ledger:aiEval`),
  because each run costs about 35 US cents. The first run got 35 of 36 right, at about 0.9 US cents a
  payment. The one miss was a guess on a three-letter name with nothing else to go on, which is exactly why
  its answers stay suggestions.

The reports are in `docs/evaluation/`. The reasoning is in ADR 17.

---

## 10. Telling families: receipts, corrections and reminders

### Three kinds of message

| Event (from the ledger) | Message | When it may go out (Nairobi time) |
|---|---|---|
| `PaymentAllocated` | A receipt: amount, student, M-Pesa code, new balance, receipt number | 06:00 to 21:00, every day |
| `AllocationReversed` | A correction, when money went to the wrong child | 06:00 to 21:00, every day |
| `FeeReminderRequested` | A reminder of the balance, with the paybill and account to use | 08:00 to 19:00, Monday to Saturday |

A typical receipt reads: "Mwangaza Academy: KES 15,000 received for Faith Wanjiru Mwangi (MA-2024-0031),
M-Pesa QK7ABC1234. Balance KES 14,000. Receipt RCT-000123." The Kiswahili version starts "Tumepokea KES
15,000 kwa...".

### How notify handles an event

All in `services/notify/src/main/java/com/jeffgicharu/karo/notify/messages/`:

1. `AccountEventsListener` reads the event from `student-accounts.v1`.
2. `MessageComposer` writes one message per guardian, in that guardian's language, from
   `src/main/resources/sms/en.properties` or `sw.properties`.
3. `QuietHours` works out the earliest moment the message may be sent.
4. `OutgoingMessages` stores it in the `sms_message` table, in the same transaction that marks the event as
   handled. Each message has a key (purpose, receipt or reminder, phone), so a repeated event adds nothing.
5. `SmsDispatcher` checks every two seconds for messages that are due and sends up to eight at once.

### When sending fails

- The provider refuses the message (an invalid number): marked `FAILED`, never retried.
- The provider is down, or the API key is wrong: tried again after 1, 5 and 15 minutes, then hourly, up to six
  attempts, never inside quiet hours.
- A reminder still unsent after 48 hours: marked `EXPIRED`, because the balance has probably changed.

The provider is Africa's Talking (`sms/AfricasTalkingSmsSender.java`). Without an API key, notify only logs
that a message would have gone out, with the phone number masked.

### Reminders

A bursar asks for them (`POST /api/ledger/reminders` with a minimum balance). The ledger picks every active
student who owes at least that much and has a guardian on record, and publishes one event per student. A
school can do this once a day (`billing/FeeReminders.java`).

### PDF receipts

Every receipt can be downloaded as a PDF: `GET /api/ledger/receipts/{id}` for staff, and
`GET /api/ledger/parent/receipts/{id}` for parents, who see only their own children's. The PDF shows the
amount in figures and words and the balance straight after the payment. A reversed receipt is stamped
"REVERSED" (`receipts/ReceiptPdf.java`).

The reasoning is in ADR 18.

---

## 11. The dashboard and the parent portal

Both live in one React app under `/app/` (`web/app/`), served by the same nginx as the product site.

### Who sees what

- **Bursars and head teachers** (`/app/overview` and the menu beside it): the day's money, the term's
  collections by class, the review queue, payments, students, arrears, reports and the audit log. Lists can
  be downloaded as CSV or Excel.
- **Parents** (`/app/family`): each child's balance, how to pay by M-Pesa, the statement and PDF receipts.
  They sign in with a six-digit code sent by text message to the number the school has for them.

### How a screen gets its data

Each screen makes one GraphQL request to the ledger (`/api/ledger/graphql`), through the gateway, which adds
the signed token as for any other call. The ledger reads the school (or the parent's phone) from that token,
never from the request, so one school cannot ask for another's data. The schema, with a description of every
field, is `services/ledger/src/main/resources/graphql/schema.graphqls`; the queries are in
`adapter/in/graphql/`.

Decisions go through the REST API instead: applying a payment, taking it back, a refund, reminders. Each
asks for a reason, which goes into the audit log.

### The audit log

`audit/AuditTrail.java` writes one sentence for every decision about money and every change to the school's
set-up, in the same transaction as the change, with who did it: the signed-in person, or the part of Karo
that acted, such as automatic matching. A database trigger makes the table append-only. Downloads of
families' details are logged too.

### Built for reading

The person presenting Karo has low vision, so every screen is checked: both themes, phone and desktop widths,
text at 200%, keyboard only, and the accessibility tree a screen reader uses. `docs/accessibility.md` lists
the screens, the method and the results; ADR 19 explains the choices.

---

## 12. When something fails: dead letters

If the ledger cannot process an event, it retries 5 times with growing pauses. Then the event is parked in
`payments.received.v1.dlt` with the error in its headers, and the ledger moves on to the next one. Nothing
is lost, and nothing is applied twice.

Once the cause is fixed, `libs/messaging/.../DeadLetterReplay.java` (an internal actuator endpoint) sends
the parked events back. Replaying twice sends nothing twice, and consumers skip anything that already
succeeded. The runbook is `docs/runbooks/dead-letters.md`.

---

## 13. Why each big decision was made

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
| AI suggests, people decide (ADR 17) | A confident wrong match moves a family's money; review is cheap | Let the model apply sure matches |
| Events carry the message's details (ADR 18) | Notify keeps working when the ledger is slow; replays show the balance at the time | Notify asks the ledger |
| One accessible web app, GraphQL reads (ADR 19) | No extra container; each screen in one request; every control checked by us | A component library; two apps |

---

## 14. Questions you will be asked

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

**"Why doesn't the AI apply matches it is sure about?"**
Because "sure" is the model's own opinion. A wrong automatic match puts one family's fees on another
child's account, and someone has to notice and reverse it. Accepting a suggestion is one click. The
evaluation shows the model is usually right, and the one confident mistake in it is the argument for
keeping a person in the loop.

**"What does the AI cost, and what stops it running away?"**
About 0.9 US cents a payment. A hard monthly cap, counted from the recorded token usage of every call, stops
it at US$4, below the Anthropic workspace's own US$5 limit. There is also an hourly limit, one call per
payment, and free reuse for identical payments. When the cap is reached, payments simply wait for the
bursar, as they would without the feature.

**"Are you sending parents' data to a third party?"**
Only what the matching needs: the reference text, amount, payer name, and the candidates' names, classes
and balances. No phone numbers ever leave Karo; only a yes or no for "is the payer a guardian of this
student". All the data in the demo is invented.

**"What if the SMS provider is down during the term-start rush?"**
Messages wait in the `sms_message` table and are retried with growing pauses. Payments carry on being
recorded and applied, because sending is a separate step in a separate service. When the provider is back,
the backlog goes out, oldest first. Notify's health shows how many messages are waiting and how long the
oldest has waited.

**"Can a parent get the same receipt twice?"**
Rarely, by design. If notify stops after the provider accepted a message but before Karo recorded it, the
message is sent again. The alternative risks never sending it. A repeated Kafka event cannot cause a
duplicate, because every message has a unique key.

**"Why GraphQL for the dashboard but REST for everything else?"**
The dashboard's screens each need several things at once (today's money, the term, the queue, arrears). One
GraphQL request gets exactly that, with types the browser can rely on. Changes are a different matter: each
needs validation, a reason and an audit record, which suit plain REST endpoints with one job each.

**"How do you know the dashboard is accessible?"**
Every screen is run through axe-core for WCAG 2.2 AA in both themes and at three widths, with text doubled,
and screenshots are looked at for overlap. Keyboard paths through the main tasks are scripted. The results,
and the problems the checks found and how they were fixed, are in `docs/accessibility.md`.

**"Why is M-Pesa validation set to always accept?"**
Rejecting sends the parent's money back over a typo. Karo's job is to deal with messy references, so it
accepts and matches afterwards.
