-- Entries written in the same moment (one transaction, or one set-up run) need a stable order: a sequence
-- that only goes up breaks the tie, so the log always reads in the order things happened.
alter table audit_event add column position bigint generated always as identity;

create index audit_event_school_order on audit_event (school_id, occurred_at desc, position desc);
