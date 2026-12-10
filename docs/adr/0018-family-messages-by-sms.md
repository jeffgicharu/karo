# 18. Family messages by SMS, driven by account events

- Status: accepted
- Date: 2026-12-10

## Context

Parents should hear straight away when their money reaches their child's account, and the school needs to
remind families who owe fees. In Kenya that means SMS: every parent has a phone that receives texts, while
smartphones, data bundles and email are not universal.

The ledger knows when an account changes. The notify service sends messages. The question is how notify
learns enough to write a message, and how to make sure families get each message once, at a sensible hour.

## Decision

- **Events carry what a message needs.** The ledger publishes `PaymentAllocated`, `AllocationReversed` and
  `FeeReminderRequested` to `student-accounts.v1` through its outbox, in the same transaction as the change.
  Each event includes the school and student names, the amount, the balance afterwards, the receipt number
  and the guardians to tell (name, phone, language). Notify never calls the ledger back.
- **Keyed by student,** so a receipt and a later correction for the same child arrive in order.
- **Once per message.** Notify queues messages and marks the event handled in one transaction. Every message
  also has a de-duplication key (purpose, allocation or reminder run, phone), so a re-delivered event sends
  nothing twice. Sending is at least once: if notify stops between the provider accepting a message and
  recording it, the message is sent again. A rare duplicate receipt is better than a lost one.
- **Quiet hours,** in Nairobi time:
  - receipts and corrections from 06:00 to 21:00 every day; a payment at 23:40 gets its receipt at 06:00;
  - reminders from 08:00 to 19:00, Monday to Saturday;
  - a reminder that has not gone out within 48 hours is dropped, because the balance has probably changed.
- **Reminders are rationed.** A school can send one round a day, only to families owing at least an amount
  the bursar chooses.
- **Wording in English and Kiswahili,** per guardian, from two template files checked against each other at
  start-up. Templates stay in the plain GSM alphabet, so a typical receipt is one text; one curly quote would
  halve the length.
- **Africa's Talking** as the provider: it is used across East Africa and has a sandbox. A refused message
  (an invalid number) is recorded and not retried. An outage, or a wrong API key, is retried with growing
  pauses, so no message is dropped for a configuration mistake. Without an API key, notify logs messages
  instead of sending them.
- **Receipts as PDF** come from the ledger, which holds the data, on request. The text message carries the
  receipt number.

## Alternatives considered

- **Notify asks the ledger for details when an event arrives.** Smaller events, but notify would fail
  whenever the ledger is slow, and replaying old events would show today's balances instead of the balance
  at the time.
- **Sending from the ledger directly.** One service fewer, but a slow SMS provider would slow down payment
  processing, and the ledger would need provider credentials.
- **WhatsApp Business.** Richer messages, but it needs approved templates, a verified business, and a
  smartphone at the parent's end.

## Consequences

- Guardians' phone numbers travel through Kafka. Kafka is on Karo's private network, and topics keep data
  for 7 days. Notify stores each message's text as the record of what each family was told.
- Delivery reports from Africa's Talking (delivered, failed at the handset) are not used yet. Notify knows
  the provider accepted a message, not that the phone received it. Adding them needs a public callback route
  and an Africa's Talking account to check the format against.
- A guardian with two children gets two receipts or two reminders, one per child. That is deliberate: each
  receipt is a separate record.
