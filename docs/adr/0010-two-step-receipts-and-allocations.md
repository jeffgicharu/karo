# 10. Receipts and allocations as separate journal entries

- Status: accepted
- Date: 2026-12-10

## Context

A payment arrives before Karo knows, or a bursar decides, which student it is for. Some payments cover
several siblings, some are matched days later, and some go to the wrong student and must be moved. The
ledger must show at every moment where every shilling is.

## Decision

Every payment produces at least two journal entries:

1. **Receipt**, when the money arrives: debit the collection account (M-Pesa paybill or bank), credit
   *Unapplied receipts*.
2. **Allocation**, when it is matched, automatically or by a bursar: debit *Unapplied receipts*, credit
   the student's receivable account.

- A split payment has one allocation per student.
- Moving money to another student is a reversal of the allocation plus a new allocation. The original
  entries stay.
- Every allocation records its method (exact reference, rule, manual or AI-assisted), confidence, reason
  and who decided.
- Balances are debit-positive for every account. A student balance below zero is credit carried forward.
- The rules are enforced in the database as well as in code:
  - a deferred constraint trigger rejects any entry that does not balance when its transaction commits;
  - row triggers reject any update or delete of journal rows.

## Alternatives considered

- **Posting straight to the student when the match is certain.** Fewer rows, but automatic and manual
  matches would then follow different paths, and the "unapplied" figure would no longer be a single
  account balance.
- **Storing only payments and allocations and deriving the books.** Simpler tables, but there would be no
  journal for an accountant to audit, and no place for invoices, credits and reversals to meet.

## Consequences

- *Unapplied receipts* is the size of the review queue in shillings. Head teachers see it directly.
- Each match costs one more journal entry. At term-start volumes (tens of thousands of payments) this is
  negligible for PostgreSQL.
- Balances are updated in the same transaction as the lines. Lines are posted in account order so
  concurrent entries lock balance rows in the same order and cannot deadlock.
