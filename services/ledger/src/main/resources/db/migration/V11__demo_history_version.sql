-- Which version of the replayed history the demo school was built from, so a release that changes the replay
-- rebuilds the demo at once rather than at the next nightly rebuild.
create table demo_history (
    school_id uuid primary key references school (id),
    version   int         not null,
    built_at  timestamptz not null
);
