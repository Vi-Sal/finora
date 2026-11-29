-- Finora Bot (Telegram). Non-destructive: new tables and one nullable column.
-- Telegram user and chat ids are 64-bit (BIGINT). Only hashes of linking tokens are stored.

-- Where a transaction was entered. Historical rows: RECURRING when a rule produced them,
-- otherwise NULL (unknown) rather than guessing.
alter table transactions add column source varchar(16)
 check (source is null or source in ('WEB','TELEGRAM','MOBILE','IMPORT','RECURRING'));
update transactions set source='RECURRING' where recurring_id is not null and source is null;
create index tx_user_source on transactions(user_id,source);

create table telegram_accounts (
 id uuid primary key default gen_random_uuid(),
 user_id uuid not null references users(id) on delete cascade,
 telegram_user_id bigint not null,
 telegram_chat_id bigint not null,
 telegram_username varchar(64),
 first_name varchar(128),
 status varchar(16) not null default 'CONNECTED' check (status in ('CONNECTED','DISCONNECTED','BLOCKED')),
 linked_at timestamptz not null default now(),
 last_active_at timestamptz,
 disconnected_at timestamptz,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 version int not null default 0
);
-- One live link per Telegram identity and per Finora account; history rows stay for audit.
create unique index telegram_accounts_live_tg on telegram_accounts(telegram_user_id) where status<>'DISCONNECTED';
create unique index telegram_accounts_live_user on telegram_accounts(user_id) where status<>'DISCONNECTED';

create table telegram_link_tokens (
 id uuid primary key default gen_random_uuid(),
 user_id uuid not null references users(id) on delete cascade,
 token_hash varchar(64) not null unique,
 status varchar(16) not null default 'ISSUED' check (status in ('ISSUED','PENDING','APPROVED','REJECTED','EXPIRED','CANCELLED')),
 pending_telegram_user_id bigint,
 pending_telegram_chat_id bigint,
 pending_username varchar(64),
 pending_first_name varchar(128),
 expires_at timestamptz not null,
 approval_expires_at timestamptz,
 consumed_at timestamptz,
 created_at timestamptz not null default now()
);
create index telegram_link_tokens_user on telegram_link_tokens(user_id,created_at desc);

create table telegram_preferences (
 telegram_account_id uuid primary key references telegram_accounts(id) on delete cascade,
 language varchar(2) not null default 'en' check (language in ('en','km')),
 default_expense_wallet_id uuid references wallets(id) on delete set null,
 default_income_wallet_id uuid references wallets(id) on delete set null,
 privacy_mode boolean not null default false,
 daily_summary_enabled boolean not null default false,
 daily_summary_time time not null default '21:00',
 weekly_summary_enabled boolean not null default false,
 weekly_summary_day int not null default 7 check (weekly_summary_day between 1 and 7),
 weekly_summary_time time not null default '20:00',
 monthly_summary_enabled boolean not null default false,
 budget_alerts boolean not null default true,
 bill_reminders boolean not null default true,
 saving_reminders boolean not null default false,
 quiet_start time,
 quiet_end time,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);

create table telegram_permissions (
 telegram_account_id uuid not null references telegram_accounts(id) on delete cascade,
 permission varchar(40) not null,
 enabled boolean not null,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 primary key (telegram_account_id, permission)
);

-- One active multi-step conversation per linked account.
create table telegram_conversations (
 telegram_account_id uuid primary key references telegram_accounts(id) on delete cascade,
 conversation_type varchar(40) not null,
 current_step varchar(40) not null,
 state_data jsonb not null default '{}',
 expires_at timestamptz not null,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 version int not null default 0
);

-- Drafts awaiting confirmation. callback_data carries only the opaque short code.
create table telegram_pending_actions (
 id uuid primary key default gen_random_uuid(),
 telegram_account_id uuid not null references telegram_accounts(id) on delete cascade,
 user_id uuid not null references users(id) on delete cascade,
 code varchar(16) not null unique,
 action_type varchar(32) not null,
 action_data jsonb not null,
 status varchar(16) not null default 'PENDING' check (status in ('PENDING','COMPLETED','CANCELLED','EXPIRED','FAILED')),
 version int not null default 0,
 idempotency_key uuid not null default gen_random_uuid(),
 resulting_entity_id uuid,
 expires_at timestamptz not null,
 confirmed_at timestamptz,
 completed_at timestamptz,
 cancelled_at timestamptz,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
create index telegram_pending_open on telegram_pending_actions(telegram_account_id,status,expires_at);

-- Durable inbox: every accepted update is stored before it is acknowledged.
create table telegram_updates (
 id uuid primary key default gen_random_uuid(),
 bot_identity varchar(64) not null,
 telegram_update_id bigint not null,
 telegram_user_id bigint,
 update_type varchar(32) not null,
 processing_payload jsonb,
 processing_status varchar(16) not null default 'RECEIVED' check (processing_status in ('RECEIVED','PROCESSING','DONE','FAILED','IGNORED')),
 retry_count int not null default 0,
 next_retry_at timestamptz,
 processing_lease_until timestamptz,
 processed_at timestamptz,
 sanitized_error varchar(200),
 created_at timestamptz not null default now(),
 unique (bot_identity, telegram_update_id)
);
create index telegram_updates_due on telegram_updates(processing_status,next_retry_at) where processing_status in ('RECEIVED','PROCESSING','FAILED');

-- Outbox for every outgoing Telegram call, including notifications.
create table telegram_outbox (
 id uuid primary key default gen_random_uuid(),
 telegram_account_id uuid references telegram_accounts(id) on delete cascade,
 chat_id bigint not null,
 notification_type varchar(40) not null,
 message_data jsonb not null,
 deduplication_key varchar(160) unique,
 delivery_status varchar(16) not null default 'PENDING' check (delivery_status in ('PENDING','SENT','FAILED','CANCELLED')),
 scheduled_at timestamptz not null default now(),
 sent_at timestamptz,
 retry_count int not null default 0,
 next_retry_at timestamptz,
 telegram_message_id bigint,
 sanitized_error varchar(200),
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
create index telegram_outbox_due on telegram_outbox(delivery_status,scheduled_at) where delivery_status='PENDING';

-- Finora notifications already delivered to Telegram.
create table telegram_notification_deliveries (
 notification_id uuid primary key references notifications(id) on delete cascade,
 telegram_account_id uuid not null references telegram_accounts(id) on delete cascade,
 created_at timestamptz not null default now()
);

create table telegram_category_aliases (
 id uuid primary key default gen_random_uuid(),
 user_id uuid not null references users(id) on delete cascade,
 alias varchar(60) not null,
 language varchar(2) not null default 'en',
 category_id uuid not null,
 foreign key (user_id, category_id) references categories(user_id, id) on delete cascade,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
create unique index telegram_category_alias_unique on telegram_category_aliases(user_id, lower(alias));

create table telegram_wallet_aliases (
 id uuid primary key default gen_random_uuid(),
 user_id uuid not null references users(id) on delete cascade,
 alias varchar(60) not null,
 wallet_id uuid not null,
 foreign key (user_id, wallet_id) references wallets(user_id, id) on delete cascade,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
create unique index telegram_wallet_alias_unique on telegram_wallet_aliases(user_id, lower(alias));
