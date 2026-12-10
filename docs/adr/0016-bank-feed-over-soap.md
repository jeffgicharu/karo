# 16. Reading the bank feed over SOAP, with a cursor

- Status: accepted
- Date: 2026-12-10

## Context

Besides M-Pesa and uploaded statements, schools want deposits at the bank to show up without anyone
uploading a file. Many Kenyan banks still expose statements to corporate customers through SOAP services
on their core-banking platforms: XML schemas, WSDLs, HTTP Basic or WS-Security credentials, and polling
rather than push.

Karo cannot use a real bank's feed, so the repository includes a simulated one, Harambee Bank (fictional),
under `simulators/bank`. It behaves the way such feeds do.

## Decision

- **Contract first.** The bank publishes an XML schema (`harambee-statements-v1.xsd`) and a WSDL generated
  from it. Intake keeps its own copy of the schema, as a client of a third party's service would, and
  generates its JAXB classes from it at build time. The bank's copy and intake's copy are separate on
  purpose: when the bank changes its schema, intake's build shows exactly what changed.
- **Spring Web Services on both sides.** The bank serves the operation with an `@Endpoint`; intake calls it
  with a `WebServiceTemplate` and a JAXB marshaller.
- **Polling with a cursor.** `GetTransactions(account, afterSequence, maxResults)` returns transactions with
  strictly increasing sequence numbers and a `HasMore` flag. Intake stores the last sequence it has seen
  per account in `bank_feed_cursor`. It moves the cursor only after the transactions are recorded, so a
  crash means re-reading a few transactions, never skipping any. Re-read transactions are ignored by their
  natural key: the bank's transaction ID.
- **HTTP Basic authentication** over the private network, which is what most legacy feeds use. WS-Security
  UsernameToken would add Apache WSS4J for no extra protection on an internal link.
- **The feed's health is reported but never takes intake down.** If the bank is unreachable, M-Pesa and
  uploads keep working, and the status page shows the feed as unknown.

## Alternatives considered

- **REST with JSON.** Simpler, and what a modern bank API would offer. But the point of this adapter is to
  show integration with the kind of service Kenyan banks actually run.
- **Push (the bank calls Karo).** Fewer requests, but legacy feeds rarely push, and the bank would need
  its own retry and outbox logic, which a polled cursor makes unnecessary.

## Consequences

- New deposits appear within one poll interval (30 seconds by default).
- Feed accounts are configuration today, one bank per deployment. A multi-bank setup would move them into
  the database with per-school credentials.
