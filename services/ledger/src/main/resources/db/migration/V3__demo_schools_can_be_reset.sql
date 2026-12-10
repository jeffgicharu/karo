-- The public demo is rebuilt from scratch every night. Its school is flagged, and only its journal rows
-- can be deleted, only by a transaction that has opted in with SET LOCAL karo.demo_reset = 'on'. Every
-- real school's journal stays strictly append-only.
alter table school add column is_demo boolean not null default false;

create or replace function forbid_journal_changes() returns trigger
    language plpgsql as
$$
declare
    row_school uuid;
begin
    if tg_op = 'DELETE' and current_setting('karo.demo_reset', true) = 'on' then
        -- Each branch reads only columns its table has; OLD is resolved field by field at run time.
        if tg_table_name = 'journal_entry' then
            row_school := old.school_id;
        else
            select e.school_id into row_school from journal_entry e where e.id = old.entry_id;
        end if;
        if exists (select 1 from school s where s.id = row_school and s.is_demo) then
            return old;
        end if;
    end if;
    raise exception 'Journal % rows are immutable; post a reversing entry instead', tg_table_name
        using errcode = 'restrict_violation';
end;
$$;
