-- Every bank statement file a school has uploaded. The fingerprint stops the same file being imported twice;
-- lines repeated across overlapping statements are caught one by one by received_payment's natural key.
create table statement_import (
    id               uuid primary key,
    school_id        uuid        not null,
    account_number   text        not null,
    format           text        not null check (format in ('CSV', 'MT940')),
    file_name        text,
    file_sha256      text        not null,
    lines            int         not null,
    credits          int         not null,
    accepted         int         not null,
    duplicates       int         not null,
    uploaded_by      text        not null,
    uploaded_at      timestamptz not null default now(),
    constraint statement_import_file_unique unique (account_number, file_sha256)
);

create index statement_import_school on statement_import (school_id, uploaded_at desc);
