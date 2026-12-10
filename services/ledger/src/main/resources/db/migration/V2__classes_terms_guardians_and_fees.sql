-- Classes and streams ("Grade 7 East"). Fee structures are set per class and term.
create table school_class (
    id         uuid primary key,
    school_id  uuid        not null references school (id),
    name       text        not null,
    stream     text,
    created_at timestamptz not null default now(),
    constraint school_class_unique unique nulls not distinct (school_id, name, stream)
);

-- Students move from a free-text class name to a class row. Existing names become classes: the last word
-- is the stream when the name has more than two words ("Grade 7 East"), otherwise there is no stream.
alter table student add column class_id uuid references school_class (id);

insert into school_class (id, school_id, name, stream)
select gen_random_uuid(),
       school_id,
       case when array_length(parts, 1) > 2 then array_to_string(parts[1:array_length(parts, 1) - 1], ' ')
            else class_name end,
       case when array_length(parts, 1) > 2 then parts[array_length(parts, 1)] end
from (select distinct school_id, class_name, regexp_split_to_array(trim(class_name), '\s+') as parts
      from student
      where class_name is not null and trim(class_name) <> '') as named;

update student s
set class_id = c.id
from school_class c
where c.school_id = s.school_id
  and trim(s.class_name) = c.name || coalesce(' ' || c.stream, '');

alter table student drop column class_name;
create index student_school_class on student (school_id, class_id);
create index student_school_name on student (school_id, lower(full_name));

create table academic_term (
    id         uuid primary key,
    school_id  uuid        not null references school (id),
    name       text        not null,
    starts_on  date        not null,
    ends_on    date        not null,
    created_at timestamptz not null default now(),
    constraint academic_term_name_unique unique (school_id, name),
    constraint academic_term_dates check (ends_on > starts_on)
);

-- Parents and guardians. One guardian can have several children at the school; phone numbers are stored
-- in 2547XXXXXXXX form, with the SHA-256 Safaricom uses for masked payer numbers.
create table guardian (
    id           uuid primary key,
    school_id    uuid        not null references school (id),
    full_name    text        not null,
    phone        text        not null,
    phone_hash   text        not null,
    relationship text,
    created_at   timestamptz not null default now(),
    constraint guardian_phone_unique unique (school_id, phone)
);

create index guardian_phone on guardian (phone);
create index guardian_phone_hash on guardian (school_id, phone_hash);

create table student_guardian (
    student_id  uuid    not null references student (id),
    guardian_id uuid    not null references guardian (id),
    is_primary  boolean not null default false,
    primary key (student_id, guardian_id)
);

create index student_guardian_guardian on student_guardian (guardian_id);

-- What a school charges for: tuition, boarding, transport, lunch...
create table fee_item (
    id         uuid primary key,
    school_id  uuid        not null references school (id),
    code       text        not null,
    name       text        not null,
    optional   boolean     not null default false,
    created_at timestamptz not null default now(),
    constraint fee_item_code_unique unique (school_id, code)
);

-- The amount of each item for one class in one term. Optional items (transport, lunch) are billed only to
-- students who take them.
create table fee_structure (
    id         uuid primary key,
    school_id  uuid        not null references school (id),
    term_id    uuid        not null references academic_term (id),
    class_id   uuid        not null references school_class (id),
    updated_at timestamptz not null default now(),
    constraint fee_structure_unique unique (term_id, class_id)
);

create table fee_structure_line (
    fee_structure_id uuid   not null references fee_structure (id) on delete cascade,
    fee_item_id      uuid   not null references fee_item (id),
    amount_minor     bigint not null check (amount_minor > 0),
    primary key (fee_structure_id, fee_item_id)
);

create table student_optional_item (
    student_id  uuid not null references student (id),
    fee_item_id uuid not null references fee_item (id),
    primary key (student_id, fee_item_id)
);

-- Invoices. A term invoice is unique per student and term, so generating a term's invoices twice bills
-- nobody twice.
create table invoice (
    id               uuid primary key,
    school_id        uuid        not null references school (id),
    student_id       uuid        not null references student (id),
    term_id          uuid references academic_term (id),
    kind             text        not null check (kind in ('TERM', 'CHARGE')),
    number           text        not null,
    total_minor      bigint      not null check (total_minor > 0),
    issued_at        timestamptz not null default now(),
    issued_by        text        not null,
    journal_entry_id uuid        not null references journal_entry (id),
    constraint invoice_number_unique unique (school_id, number),
    constraint invoice_term_needs_term check (kind <> 'TERM' or term_id is not null)
);

create unique index invoice_one_per_student_term on invoice (student_id, term_id) where kind = 'TERM';
create index invoice_school_term on invoice (school_id, term_id);

create table invoice_line (
    invoice_id   uuid   not null references invoice (id),
    line_number  int    not null,
    fee_item_id  uuid references fee_item (id),
    description  text   not null,
    amount_minor bigint not null check (amount_minor > 0),
    primary key (invoice_id, line_number)
);

-- Reductions of what a student owes: bursaries, sibling discounts, waivers.
create table student_credit (
    id               uuid primary key,
    school_id        uuid        not null references school (id),
    student_id       uuid        not null references student (id),
    term_id          uuid references academic_term (id),
    kind             text        not null check (kind in ('BURSARY', 'DISCOUNT', 'WAIVER')),
    description      text        not null,
    amount_minor     bigint      not null check (amount_minor > 0),
    granted_by       text        not null,
    granted_at       timestamptz not null default now(),
    journal_entry_id uuid        not null references journal_entry (id)
);

create index student_credit_student on student_credit (school_id, student_id);

-- Gap-free document numbers per school, for invoices and receipts.
create table document_sequence (
    school_id  uuid   not null references school (id),
    kind       text   not null,
    next_value bigint not null default 1,
    primary key (school_id, kind)
);
