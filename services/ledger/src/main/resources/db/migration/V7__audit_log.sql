-- Who did what, for every decision about money and every change to a school's set-up. Like the journal,
-- the log is append-only: only the nightly demo reset may delete, and only the demo school's rows.
create table audit_event (
    id           uuid primary key,
    school_id    uuid        not null references school (id),
    occurred_at  timestamptz not null default now(),
    -- A staff user's ID, or a named part of Karo such as system:matching.
    actor        text        not null,
    actor_name   text        not null,
    action       text        not null,
    subject_type text        not null,
    subject_id   uuid,
    summary      text        not null,
    details      jsonb
);

create index audit_event_school_time on audit_event (school_id, occurred_at desc);
create index audit_event_school_action on audit_event (school_id, action, occurred_at desc);

create function forbid_audit_changes() returns trigger
    language plpgsql as
$$
begin
    if tg_op = 'DELETE' and current_setting('karo.demo_reset', true) = 'on'
            and exists (select 1 from school s where s.id = old.school_id and s.is_demo) then
        return old;
    end if;
    raise exception 'The audit log is append-only' using errcode = 'restrict_violation';
end;
$$;

create trigger audit_event_append_only
    before update or delete on audit_event
    for each row execute function forbid_audit_changes();
