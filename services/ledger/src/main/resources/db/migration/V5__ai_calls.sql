-- Every call to the AI assistant: what it cost and how it ended. The monthly budget and the hourly rate
-- limit are enforced from this table, and a payment is never sent twice unless the first call failed.
create table ai_call (
    id                 uuid primary key,
    school_id          uuid          not null references school (id),
    payment_id         uuid          not null references payment (id),
    fingerprint        text          not null,
    model              text,
    outcome            text          not null check (outcome in ('SUGGESTED', 'NO_MATCH', 'REUSED', 'REFUSED', 'INVALID', 'ERROR')),
    input_tokens       bigint        not null default 0,
    output_tokens      bigint        not null default 0,
    cache_read_tokens  bigint        not null default 0,
    cache_write_tokens bigint        not null default 0,
    cost_usd           numeric(10, 6) not null default 0,
    called_at          timestamptz   not null default now()
);

create index ai_call_payment on ai_call (payment_id);
create index ai_call_called_at on ai_call (called_at);
create index ai_call_fingerprint on ai_call (fingerprint, called_at desc) where outcome = 'SUGGESTED';
