-- Every payment notification intake has accepted, from any channel. The natural key makes repeated
-- notifications (M-Pesa retries, a bank file uploaded twice) harmless.
create table received_payment (
    id                 uuid primary key,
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
    raw_payload        jsonb       not null,
    received_at        timestamptz not null default now(),
    constraint received_payment_natural_key unique (channel, collection_account, external_reference)
);

create index received_payment_received_at on received_payment (received_at desc);

-- Transactional outbox: events written in the same transaction as the change that caused them.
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

-- Events this service has already applied, for consumer-side de-duplication.
create table processed_event (
    consumer     text        not null,
    event_id     uuid        not null,
    processed_at timestamptz not null default now(),
    primary key (consumer, event_id)
);
