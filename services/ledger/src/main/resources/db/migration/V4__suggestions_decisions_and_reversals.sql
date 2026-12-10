-- A payment can be flagged for refund by the school (Karo never moves money; the school refunds it and
-- Karo records the decision).
alter table payment drop constraint payment_status_check;
alter table payment add constraint payment_status_check
    check (status in ('MATCHED', 'PARTIALLY_ALLOCATED', 'UNMATCHED', 'UNROUTED', 'REFUND_REQUESTED'));

-- How the matching rules or the AI assistant propose to apply a payment that was not applied automatically.
create table payment_suggestion (
    id           uuid primary key,
    school_id    uuid          not null references school (id),
    payment_id   uuid          not null references payment (id),
    source       text          not null check (source in ('RULES', 'AI')),
    rank         int           not null,
    confidence   numeric(4, 3) not null check (confidence between 0 and 1),
    shares       jsonb         not null,
    evidence     jsonb         not null,
    created_at   timestamptz   not null default now(),
    dismissed_at timestamptz,
    dismissed_by text,
    constraint payment_suggestion_rank_unique unique (payment_id, source, rank)
);

create index payment_suggestion_payment on payment_suggestion (payment_id) where dismissed_at is null;

-- Review decisions that are not allocations, so every decision about a payment has an owner and a reason.
create table payment_decision (
    id         uuid primary key,
    school_id  uuid        not null references school (id),
    payment_id uuid        not null references payment (id),
    action     text        not null check (action in ('REFUND_REQUESTED', 'ALLOCATION_REVERSED', 'SUGGESTION_DISMISSED')),
    reason     text        not null,
    decided_by text        not null,
    decided_at timestamptz not null default now(),
    details    jsonb
);

create index payment_decision_payment on payment_decision (payment_id, decided_at);

-- An allocation is never deleted; a reversal posts an opposite journal entry and marks it here.
alter table payment_allocation add column reversed_at timestamptz;
alter table payment_allocation add column reversal_entry_id uuid references journal_entry (id);
