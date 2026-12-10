# 21. Due dates decide arrears, not invoice dates

- Status: accepted
- Date: 2026-12-10

## Context

Schools invoice the next term ahead: a month before January, a week before the other terms. Karo counted a
fee as owed and ageing from the day it was invoiced. In December that put the whole of next term's fees into
arrears, aged them before the term had started, and would have texted every family a reminder about fees
they did not yet have to pay. A bursar looking at "owed by families" could not tell what was actually late.

## Decision

- **Every invoice has a due date.** A term's invoices are due on the term's first day, or on the day they are
  issued if the term has already started. A one-off charge is due two weeks after it is made. The bursar can
  set another date when invoicing a term or adding a charge.
- **Owed and overdue are different figures.** What a student owes is everything charged less everything paid,
  as before. What is overdue is that balance less whatever was invoiced for later dates, never below zero.
  Because payments clear the oldest fees first (ADR 10), whatever is still owed belongs to the newest invoices,
  so subtracting the fees not yet due leaves exactly what is late.
- **Only the overdue figure drives arrears.** The arrears list, the ageing report (counted from the due date
  of the oldest overdue fee), the overview's overdue figure, the arrears export and fee reminders use it.
  Reminder texts say "overdue fees".
- **Statements show everything.** Statements, balances and the parents' "paying this clears the balance"
  line still include fees not yet due, with each invoice's due date beside it, so nobody is surprised.
  Student and family pages say how much of a balance is overdue, and the overview shows what falls due next,
  and when, as a separate figure.

## Alternatives considered

- **Issue invoices only on the due date.** Simplest for the arithmetic, but schools want families to see next
  term's fees early, and early payers need something to pay against.
- **Store an overdue amount on each invoice and update it as payments arrive.** Faster to read, but it
  duplicates what the journal already says and must be kept right through reversals and credits.
- **Instalment plans with several due dates per invoice.** What some schools offer, but no school asked for it
  yet; the design leaves room for it by keeping the due date on the invoice.

## Consequences

- The overdue figure is worked out on each read, with one indexed sum per student. That is cheap at a school's
  scale (hundreds or a few thousand students).
- Existing invoices were given due dates by the same rules when the column was added.
- A school that wants a fee overdue the moment it is invoiced sets the due date to the invoice date.
