-- People who sign in with email and password: platform admins, school admins and bursars. Parents sign in
-- with a phone number and a one-time code and have no row here.
create table staff_user (
    id                uuid primary key,
    email             text        not null,
    display_name      text        not null,
    password_hash     text        not null,
    role              text        not null check (role in ('PLATFORM_ADMIN', 'SCHOOL_ADMIN', 'BURSAR')),
    school_id         uuid,
    status            text        not null default 'ACTIVE' check (status in ('ACTIVE', 'DISABLED')),
    created_at        timestamptz not null default now(),
    last_signed_in_at timestamptz,
    constraint staff_user_school_required check (role = 'PLATFORM_ADMIN' or school_id is not null)
);

create unique index staff_user_email on staff_user (lower(email));
create index staff_user_school on staff_user (school_id);
