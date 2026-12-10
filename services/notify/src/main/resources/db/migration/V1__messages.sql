-- Events this service has already handled, for consumer-side de-duplication.
create table processed_event (
    consumer     text        not null,
    event_id     uuid        not null,
    processed_at timestamptz not null default now(),
    primary key (consumer, event_id)
);

-- Every text message Karo means to send, kept as the record of what each family was told.
create table sms_message (
    id                  uuid primary key,
    school_id           uuid        not null,
    kind                text        not null check (kind in ('RECEIPT', 'REVERSAL', 'REMINDER')),
    -- One message per purpose and recipient, however many times the triggering event is delivered.
    dedupe_key          text        not null unique,
    recipient_phone     text        not null,
    recipient_name      text,
    language            text        not null,
    body                text        not null,
    segments            int         not null,
    status              text        not null check (status in ('PENDING', 'SENDING', 'SENT', 'FAILED', 'EXPIRED')),
    attempts            int         not null default 0,
    -- When the message may next be tried: after quiet hours, or after a back-off.
    next_attempt_at     timestamptz not null,
    -- A message that is still relevant only until then, such as a reminder. Null means no limit.
    expires_at          timestamptz,
    leased_until        timestamptz,
    provider            text,
    provider_message_id text,
    provider_cost       text,
    last_error          text,
    created_at          timestamptz not null default now(),
    sent_at             timestamptz
);

create index sms_message_due on sms_message (next_attempt_at) where status in ('PENDING', 'SENDING');
create index sms_message_school on sms_message (school_id, created_at desc);
