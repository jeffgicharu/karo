-- When each invoice must be paid by. Fees become arrears only after this day, so a term invoiced a month
-- ahead is owed but not overdue. Term invoices are due when the term starts (or on the day they were issued,
-- if that was later); one-off charges two weeks after they were made.
alter table invoice add column due_on date;

update invoice i
set due_on = greatest(t.starts_on, (i.issued_at at time zone 'Africa/Nairobi')::date)
from academic_term t
where t.id = i.term_id and i.kind = 'TERM';

update invoice
set due_on = (issued_at at time zone 'Africa/Nairobi')::date + 14
where due_on is null;

alter table invoice alter column due_on set not null;

create index invoice_student_due on invoice (student_id, due_on);
