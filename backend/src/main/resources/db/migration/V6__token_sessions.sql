-- One row per signed-in device. The access and refresh JWTs both carry this row's id (sid);
-- every request checks it, so revoking the row signs that device out immediately.
-- Only SHA-256 hashes of refresh tokens are stored. Non-destructive: new table only.
create table auth_sessions (
 id uuid primary key default gen_random_uuid(),
 user_id uuid not null references users(id) on delete cascade,
 refresh_hash varchar(64) not null,
 -- Hash replaced by the latest rotation, accepted briefly so two tabs refreshing together are
 -- not mistaken for a stolen token.
 previous_hash varchar(64),
 rotated_at timestamptz,
 remember boolean not null default false,
 user_agent varchar(255),
 ip_address varchar(64),
 created_at timestamptz not null default now(),
 last_used_at timestamptz not null default now(),
 expires_at timestamptz not null,
 revoked_at timestamptz,
 revoke_reason varchar(40)
);
create index auth_sessions_active on auth_sessions (user_id) where revoked_at is null;
