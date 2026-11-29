-- Username/password sign-in alongside the existing Google identity. Non-destructive:
-- only adds nullable columns, relaxes google_sub to optional, and adds unique indexes.
alter table users alter column google_sub drop not null;
alter table users
 add column username varchar(40),
 add column password_hash text,
 add column otp_hash text,
 add column otp_expires_at timestamptz,
 add column must_change_password boolean not null default false,
 add column password_changed_at timestamptz,
 add column failed_logins int not null default 0,
 add column locked_until timestamptz,
 add constraint users_identity_present check (google_sub is not null or username is not null),
 add constraint users_username_format check (username is null or username ~ '^[A-Za-z0-9._-]{3,40}$');
create unique index users_username_ci on users (lower(username)) where username is not null;
create unique index users_password_email_ci on users (lower(email)) where username is not null;
