-- Schools are the tenants. Every other table carries school_id, and every query filters by it.
create table school (
    id         uuid primary key,
    name       text        not null,
    slug       text        not null unique,
    created_at timestamptz not null default now()
);

-- Paybills and bank accounts a school collects fees into. A payment's collection account decides which
-- school it belongs to, so an account number can belong to only one school.
create table collection_account (
    id             uuid primary key,
    school_id      uuid        not null references school (id),
    channel        text        not null check (channel in ('MPESA_PAYBILL', 'BANK_ACCOUNT')),
    account_number text        not null,
    label          text        not null,
    created_at     timestamptz not null default now(),
    constraint collection_account_number_unique unique (channel, account_number)
);

create index collection_account_school on collection_account (school_id);

create table student (
    id               uuid primary key,
    school_id        uuid        not null references school (id),
    admission_number text        not null,
    -- Same normalisation as AccountReferences.normalise in the application: letters and digits, upper case.
    admission_key    text        not null generated always as (upper(regexp_replace(admission_number, '[^A-Za-z0-9]', '', 'g'))) stored,
    full_name        text        not null,
    class_name       text,
    status           text        not null default 'ACTIVE' check (status in ('ACTIVE', 'LEFT')),
    created_at       timestamptz not null default now(),
    constraint student_admission_number_unique unique (school_id, admission_number)
);

create unique index student_admission_key on student (school_id, admission_key);

-- The school's ledger accounts. Balances are debit-positive for every kind of account: a student
-- receivable above zero means fees are owed, below zero means the family has paid ahead.
create table ledger_account (
    id            uuid primary key,
    school_id     uuid        not null references school (id),
    code          text        not null,
    name          text        not null,
    kind          text        not null check (kind in ('ASSET', 'LIABILITY', 'INCOME', 'EXPENSE')),
    student_id    uuid references student (id),
    balance_minor bigint      not null default 0,
    created_at    timestamptz not null default now()
);

create unique index ledger_account_school_code on ledger_account (school_id, code) where student_id is null;
create unique index ledger_account_student on ledger_account (student_id) where student_id is not null;

create table journal_entry (
    id                uuid primary key,
    school_id         uuid        not null references school (id),
    entry_type        text        not null check (entry_type in ('RECEIPT', 'ALLOCATION', 'INVOICE', 'CREDIT', 'REVERSAL')),
    description       text        not null,
    effective_at      timestamptz not null,
    recorded_at       timestamptz not null default now(),
    recorded_by       text        not null,
    source_type       text,
    source_id         uuid,
    reverses_entry_id uuid references journal_entry (id)
);

create index journal_entry_school_effective on journal_entry (school_id, effective_at desc);
create index journal_entry_source on journal_entry (source_type, source_id);

create table journal_line (
    id                  bigint generated always as identity primary key,
    entry_id            uuid   not null references journal_entry (id),
    ledger_account_id   uuid   not null references ledger_account (id),
    side                char(1) not null check (side in ('D', 'C')),
    amount_minor        bigint not null check (amount_minor > 0),
    balance_after_minor bigint not null
);

create index journal_line_account on journal_line (ledger_account_id, id);
create index journal_line_entry on journal_line (entry_id);

-- The journal is append-only. A mistake is corrected with a reversing entry, never an edit.
create function forbid_journal_changes() returns trigger
    language plpgsql as
$$
begin
    raise exception 'Journal % rows are immutable; post a reversing entry instead', tg_table_name
        using errcode = 'restrict_violation';
end;
$$;

create trigger journal_entry_immutable
    before update or delete on journal_entry
    for each row execute function forbid_journal_changes();

create trigger journal_line_immutable
    before update or delete on journal_line
    for each row execute function forbid_journal_changes();

-- Every entry must balance when its transaction commits, whatever code wrote it.
create function check_journal_entry_balanced() returns trigger
    language plpgsql as
$$
declare
    net bigint;
begin
    select coalesce(sum(case side when 'D' then amount_minor else -amount_minor end), 0)
    into net
    from journal_line
    where entry_id = new.entry_id;
    if net <> 0 then
        raise exception 'Journal entry % does not balance: debits and credits differ by %', new.entry_id, net
            using errcode = 'check_violation';
    end if;
    return null;
end;
$$;

create constraint trigger journal_line_balanced
    after insert on journal_line
    deferrable initially deferred
    for each row execute function check_journal_entry_balanced();

-- Payments as the ledger sees them. school_id is null for money paid into an account no school owns.
create table payment (
    id                 uuid primary key,
    school_id          uuid references school (id),
    channel            text        not null,
    collection_account text        not null,
    external_reference text        not null,
    account_reference  text,
    amount_minor       bigint      not null check (amount_minor > 0),
    currency           char(3)     not null,
    paid_at            timestamptz not null,
    payer_name         text,
    payer_phone        text,
    payer_phone_hash   text,
    narrative          text,
    status             text        not null check (status in ('MATCHED', 'PARTIALLY_ALLOCATED', 'UNMATCHED', 'UNROUTED')),
    unallocated_minor  bigint      not null check (unallocated_minor >= 0),
    received_at        timestamptz not null default now(),
    constraint payment_natural_key unique (channel, collection_account, external_reference),
    constraint payment_allocation_within_amount check (unallocated_minor <= amount_minor)
);

create index payment_school_status on payment (school_id, status, paid_at desc);
create index payment_school_paid_at on payment (school_id, paid_at desc);

-- Every decision to apply money to a student: who or what decided, how sure, and why.
create table payment_allocation (
    id               uuid primary key,
    school_id        uuid          not null references school (id),
    payment_id       uuid          not null references payment (id),
    student_id       uuid          not null references student (id),
    amount_minor     bigint        not null check (amount_minor > 0),
    method           text          not null check (method in ('EXACT_REFERENCE', 'RULE', 'MANUAL', 'AI_ASSISTED')),
    confidence       numeric(4, 3) check (confidence between 0 and 1),
    reason           text          not null,
    decided_by       text          not null,
    decided_at       timestamptz   not null default now(),
    journal_entry_id uuid          not null references journal_entry (id)
);

create index payment_allocation_payment on payment_allocation (payment_id);
create index payment_allocation_student on payment_allocation (school_id, student_id, decided_at desc);

-- Transactional outbox and consumer de-duplication; see docs/adr/0006.
create table outbox_event (
    position      bigint generated always as identity,
    id            uuid primary key,
    topic         text        not null,
    partition_key text        not null,
    event_type    text        not null,
    event_version int         not null,
    payload       jsonb       not null,
    occurred_at   timestamptz not null,
    published_at  timestamptz
);

create index outbox_event_unpublished on outbox_event (position) where published_at is null;
create index outbox_event_published_at on outbox_event (published_at) where published_at is not null;

create table processed_event (
    consumer     text        not null,
    event_id     uuid        not null,
    processed_at timestamptz not null default now(),
    primary key (consumer, event_id)
);
