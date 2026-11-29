-- Finora 1.7: native username/password sign-in with Telegram identity verification.
-- Non-destructive: adds columns, tables and indexes; relaxes NOT NULL on the legacy email column
-- (new accounts have no email). Legacy google_sub/email/otp columns stay until an approved
-- cleanup migration after every existing user has migrated.

-- ---------------------------------------------------------------- users
alter table users alter column email drop not null;
alter table users
 add column normalized_username varchar(32),
 add column phone_number varchar(20),
 add column phone_number_source varchar(24) check (phone_number_source in ('TELEGRAM_CONTACT')),
 add column phone_number_shared_at timestamptz,
 -- Existing accounts must verify ownership, connect Telegram and set a new password once.
 add column auth_migration_required boolean not null default false,
 add constraint users_phone_e164 check (phone_number is null or phone_number ~ '^\+[1-9][0-9]{6,14}$');
create unique index users_normalized_username on users (normalized_username) where normalized_username is not null;

-- Every account that exists now predates Telegram verification.
update users set auth_migration_required = true where status = 'ACTIVE';

-- ---------------------------------------------------------------- telegram identity
alter table telegram_accounts
 add column last_name varchar(128),
 add column language_code varchar(16),
 add column verified_at timestamptz;

-- ---------------------------------------------------------------- registration / migration requests
-- A browser-bound request that walks PROFILE_CREATED -> TELEGRAM_PENDING -> TELEGRAM_CONNECTED ->
-- OTP_PENDING -> OTP_VERIFIED -> COMPLETED (or EXPIRED / CANCELLED). kind=MIGRATION carries the
-- existing user_id whose data is preserved.
create table auth_registrations (
 id uuid primary key default gen_random_uuid(),
 kind varchar(16) not null default 'REGISTRATION' check (kind in ('REGISTRATION','MIGRATION')),
 user_id uuid references users(id) on delete cascade,
 full_name varchar(100) not null,
 username varchar(32) not null,
 normalized_username varchar(32) not null,
 token_hash varchar(64) not null unique,
 token_consumed_at timestamptz,
 browser_binding_hash varchar(64) not null,
 -- Short random id used in Telegram callback data (never the token).
 code varchar(16) not null unique,
 status varchar(24) not null default 'TELEGRAM_PENDING' check (status in
   ('PROFILE_CREATED','TELEGRAM_PENDING','TELEGRAM_CONNECTED','OTP_PENDING','OTP_VERIFIED','PASSWORD_PENDING','COMPLETED','EXPIRED','CANCELLED')),
 problem varchar(40),
 telegram_user_id bigint,
 telegram_chat_id bigint,
 telegram_username varchar(64),
 telegram_first_name varchar(128),
 telegram_last_name varchar(128),
 telegram_language_code varchar(16),
 phone_status varchar(16) not null default 'NONE' check (phone_status in ('NONE','REQUESTED','SHARED','SKIPPED')),
 phone_number varchar(20),
 phone_number_shared_at timestamptz,
 token_expires_at timestamptz not null,
 expires_at timestamptz not null,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 completed_at timestamptz,
 version int not null default 0
);
create index auth_registrations_open_tg on auth_registrations (telegram_user_id)
 where status not in ('COMPLETED','EXPIRED','CANCELLED');
create index auth_registrations_expiry on auth_registrations (expires_at)
 where status not in ('COMPLETED','EXPIRED','CANCELLED');
-- One open registration per username at a time.
create unique index auth_registrations_open_username on auth_registrations (normalized_username)
 where status not in ('COMPLETED','EXPIRED','CANCELLED');

-- ---------------------------------------------------------------- one-time passwords
create table auth_otp_challenges (
 id uuid primary key default gen_random_uuid(),
 purpose varchar(24) not null check (purpose in ('REGISTRATION','PASSWORD_RESET','ACCOUNT_MIGRATION','TELEGRAM_RELINK','SENSITIVE_ACTION')),
 user_id uuid references users(id) on delete cascade,
 registration_id uuid references auth_registrations(id) on delete cascade,
 -- HMAC-SHA256(server secret, id:purpose:code); the code itself is never stored.
 otp_hash varchar(64) not null,
 attempt_count int not null default 0,
 expires_at timestamptz not null,
 consumed_at timestamptz,
 invalidated_at timestamptz,
 -- Password reset: binds the challenge to the browser that asked for it, and carries the
 -- short-lived authorization issued after the code is verified.
 browser_binding_hash varchar(64),
 reset_token_hash varchar(64),
 reset_token_expires_at timestamptz,
 created_at timestamptz not null default now(),
 check (user_id is not null or registration_id is not null)
);
create index auth_otp_user on auth_otp_challenges (user_id, purpose, created_at desc);
create index auth_otp_registration on auth_otp_challenges (registration_id, purpose, created_at desc);
create index auth_otp_cleanup on auth_otp_challenges (expires_at);

-- ---------------------------------------------------------------- recovery codes
create table auth_recovery_codes (
 id uuid primary key default gen_random_uuid(),
 user_id uuid not null references users(id) on delete cascade,
 code_hash varchar(64) not null unique,
 used_at timestamptz,
 created_at timestamptz not null default now()
);
create index auth_recovery_user on auth_recovery_codes (user_id) where used_at is null;

-- ---------------------------------------------------------------- rate limits (fixed windows)
create table auth_rate_limits (
 bucket varchar(160) not null,
 window_start timestamptz not null,
 hits int not null default 0,
 primary key (bucket, window_start)
);
create index auth_rate_limits_cleanup on auth_rate_limits (window_start);
