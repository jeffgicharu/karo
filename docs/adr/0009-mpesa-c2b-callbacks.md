# 9. Receiving M-Pesa C2B callbacks

- Status: accepted
- Date: 2026-12-10

## Context

Each school collects fees through its own M-Pesa paybill. Safaricom's Daraja C2B API sends two callbacks
per payment to URLs registered for the paybill:

- a **validation** request, which can accept or reject the payment before it completes;
- a **confirmation** once it has completed.

Daraja does not sign these requests. It retries confirmations it believes failed, so the same payment can
arrive more than once. It also rejects registered URLs containing words such as "mpesa", "safaricom",
"exe", "cmd", "sql" or "query".

Depending on the account and API version, the payer's phone number arrives in full, partly masked, or as a
SHA-256 hash.

## Decision

- **Validation always accepts.** Rejecting would bounce a parent's money over a typo in the account
  number. A payment Karo cannot match goes to the bursar's review queue instead.
- **The callback URLs carry a secret token** (`/api/intake/c2b/<token>/confirm`). The token is 48 hex
  characters, generated once and kept as a deployment secret. Hex cannot spell any of Daraja's banned
  words. A request with the wrong token gets a 404, as if the path did not exist. Intake compares tokens
  in constant time.
- **Confirmations are stored once by their natural key**, `(channel, paybill, TransID)`, with a unique
  constraint. A retry is answered "accepted" and changes nothing.
- **The raw body is stored** alongside the parsed payment, for disputes and audit.
- **Phone numbers are kept in whatever form arrives.** Full numbers are normalised to `2547XXXXXXXX` and
  hashed the same way Safaricom does, so matching can compare hashes when only a hash is available.
- `TransTime` is local Kenyan time with no zone, and is read as `Africa/Nairobi`.

## Alternatives considered

- **An IP allow-list of Safaricom's servers.** Useful as an extra layer, but the published ranges change,
  and behind Cloudflare the client IP has to be taken from a header. The token works without either.
- **Rejecting unknown account numbers at validation.** This is what some integrations do. It pushes the
  cost of a typo onto the parent and the school, which is the problem Karo exists to remove.

## Consequences

- If a confirmation never arrives (Daraja does not retry forever), the payment is missing until the
  school's M-Pesa statement is imported. Statement import is the reconciliation backstop.
- Rotating the token means registering new URLs with Safaricom.
