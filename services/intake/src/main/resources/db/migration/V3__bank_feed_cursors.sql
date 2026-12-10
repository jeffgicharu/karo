-- How far intake has read each bank feed. The cursor moves after payments are recorded, so a crash re-reads
-- a few transactions, which received_payment's natural key then ignores.
create table bank_feed_cursor (
    account_number text primary key,
    last_sequence  bigint      not null default 0,
    last_polled_at timestamptz,
    last_error     text
);
