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

create table processed_event (
    consumer     text        not null,
    event_id     uuid        not null,
    processed_at timestamptz not null default now(),
    primary key (consumer, event_id)
);
