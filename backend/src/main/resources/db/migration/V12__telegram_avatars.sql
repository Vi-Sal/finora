-- Finora 1.10: Telegram profile photos as account avatars.
-- Additive only. A small copy of the user's current Telegram profile photo is stored here, never
-- Telegram's file URL (it embeds the bot token and expires). Users can opt out; opting out deletes
-- the stored copy.
create table user_avatars (
 user_id uuid primary key references users(id) on delete cascade,
 content bytea not null check (octet_length(content) <= 524288),
 content_type varchar(32) not null check (content_type in ('image/jpeg','image/png')),
 source varchar(16) not null default 'TELEGRAM' check (source in ('TELEGRAM')),
 telegram_file_unique_id varchar(64),
 fetched_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);

alter table users
 add column use_telegram_photo boolean not null default true,
 add column avatar_checked_at timestamptz;
