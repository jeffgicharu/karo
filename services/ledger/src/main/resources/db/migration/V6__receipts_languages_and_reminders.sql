-- Every application of money to a student gets the school's next receipt number. Older rows have none.
alter table payment_allocation add column receipt_number text;
create unique index payment_allocation_receipt on payment_allocation (school_id, receipt_number)
    where receipt_number is not null;

-- The language a guardian wants text messages in.
alter table guardian add column sms_language text not null default 'en'
    check (sms_language in ('en', 'sw'));

-- A bursar's request to remind families of outstanding balances. Kept to limit how often families are sent
-- reminders, and as a record of who asked.
create table reminder_run (
    id                    uuid primary key,
    school_id             uuid        not null references school (id),
    minimum_balance_minor bigint      not null check (minimum_balance_minor > 0),
    students              int         not null,
    requested_by          text        not null,
    requested_at          timestamptz not null default now()
);

create index reminder_run_school on reminder_run (school_id, requested_at desc);
