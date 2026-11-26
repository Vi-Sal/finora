create domain currency_code as varchar(3) check(value in ('USD','KHR'));
create domain money_value as numeric(19,4);
create domain fx_rate as numeric(19,8) check(value>0);
create table users (
 id uuid primary key default gen_random_uuid(), google_sub varchar(255) not null unique, email text not null,
 full_name varchar(160) not null, picture text, status varchar(16) not null default 'ACTIVE',
 last_login timestamptz not null default now(), created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create table wallets (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, name varchar(100) not null check (length(trim(name))>0), type text not null check(type in('CASH','BANK_ACCOUNT','SAVINGS_ACCOUNT','E_WALLET','INVESTMENT_ACCOUNT','OTHER')), currency currency_code not null,
 icon text not null default 'Wallet', color text not null default '#2563EB', description text, liquid boolean not null default true,
 archived boolean not null default false, position int not null default 0, created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table user_preferences (user_id uuid primary key references users on delete cascade, currency currency_code not null default 'USD', timezone text not null default 'Asia/Phnom_Penh',
 theme text not null default 'system' check(theme in('light','dark','system')), language text not null default 'en', privacy boolean not null default false,
 onboarded boolean not null default false, reduced_motion boolean not null default false, notifications_enabled boolean not null default true,
 week_start int not null default 1 check(week_start between 1 and 7), cycle_start int not null default 1 check(cycle_start between 1 and 28),
 dashboard_layout text not null default 'comfortable', safety_buffer money_value not null default 0 check(safety_buffer>=0), default_wallet uuid , foreign key(user_id,default_wallet) references wallets(user_id,id));
create table categories (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, name varchar(100) not null check (length(trim(name))>0), type text not null check(type in ('INCOME','EXPENSE')), icon text not null default 'Tag',
 color text not null default '#2563EB', archived boolean not null default false, favorite boolean not null default false, unique(user_id,type,name), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table exchange_rates (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, effective_date date not null, khr_per_usd fx_rate not null, unique(user_id,effective_date), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table recurring_transactions (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, name varchar(100) not null check (length(trim(name))>0), type text not null check(type in ('INCOME','EXPENSE')), wallet_id uuid not null, foreign key(user_id,wallet_id) references wallets(user_id,id), category_id uuid not null, foreign key(user_id,category_id) references categories(user_id,id),
 amount money_value not null check(amount>0), frequency text not null check(frequency in ('DAILY','WEEKLY','MONTHLY','QUARTERLY','YEARLY','CUSTOM')),
 interval_days int not null default 1 check(interval_days>0), start_date date not null, next_date date not null, auto_post boolean not null default false,
 paused boolean not null default false, created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table transactions (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, type text not null check(type in ('INCOME','EXPENSE','TRANSFER','OPENING','ADJUSTMENT','REFUND','FEE')), title varchar(160) not null,
 amount money_value not null check(amount>0), currency currency_code not null, wallet_id uuid not null, foreign key(user_id,wallet_id) references wallets(user_id,id), destination_wallet_id uuid , foreign key(user_id,destination_wallet_id) references wallets(user_id,id),
 destination_amount money_value, destination_currency currency_code, agreed_rate fx_rate, historical_rate fx_rate, category_id uuid , foreign key(user_id,category_id) references categories(user_id,id),
 transaction_date date not null, description text, status text not null default 'POSTED' check(status in('POSTED','REVERSED')),
 parent_id uuid, recurring_id uuid , foreign key(user_id,recurring_id) references recurring_transactions(user_id,id), check(wallet_id<>destination_wallet_id), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id), foreign key(user_id,parent_id) references transactions(user_id,id));
create table transaction_entries (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, transaction_id uuid not null, foreign key(user_id,transaction_id) references transactions(user_id,id), wallet_id uuid not null, foreign key(user_id,wallet_id) references wallets(user_id,id), signed_amount money_value not null check(signed_amount<>0), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table tags (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, name varchar(100) not null check (length(trim(name))>0), unique(user_id,name), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table transaction_tags (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, transaction_id uuid not null, foreign key(user_id,transaction_id) references transactions(user_id,id), tag_id uuid not null, foreign key(user_id,tag_id) references tags(user_id,id), unique(transaction_id,tag_id), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table transaction_attachments (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, transaction_id uuid not null, foreign key(user_id,transaction_id) references transactions(user_id,id), storage_key text not null unique, media_type text not null, byte_size int not null check(byte_size>0), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table budgets (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, name varchar(100) not null check (length(trim(name))>0), category_id uuid , foreign key(user_id,category_id) references categories(user_id,id), currency currency_code not null, amount money_value not null check(amount>0),
 start_date date not null, end_date date not null, check(end_date>=start_date), threshold numeric not null default 80 check(threshold>0 and threshold<=100),
 rollover boolean not null default false, archived boolean not null default false, created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table saving_goals (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, name varchar(100) not null check (length(trim(name))>0), description text, icon text not null default 'Target', priority int not null default 1,
 currency currency_code not null, target_amount money_value not null check(target_amount>0), target_date date not null, planned_amount money_value not null default 0 check(planned_amount>=0),
 frequency text not null default 'MONTHLY' check(frequency in ('DAILY','WEEKLY','MONTHLY')), status text not null default 'ACTIVE' check(status in ('ACTIVE','COMPLETED','PAUSED','CANCELLED')), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table saving_contributions (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, saving_goal_id uuid not null, foreign key(user_id,saving_goal_id) references saving_goals(user_id,id), wallet_id uuid not null, foreign key(user_id,wallet_id) references wallets(user_id,id), signed_amount money_value not null check(signed_amount<>0), contribution_date date not null, historical_rate fx_rate, created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table recurring_occurrences (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, rule_id uuid not null, foreign key(user_id,rule_id) references recurring_transactions(user_id,id), scheduled_date date not null, status text not null default 'PENDING' check(status in('PENDING','POSTED','SKIPPED')),
 transaction_id uuid , foreign key(user_id,transaction_id) references transactions(user_id,id), unique(rule_id,scheduled_date), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table notifications (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, kind text not null, title text not null, body text not null, path text not null, dedupe_key text not null, is_read boolean not null default false, unique(user_id,dedupe_key), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table audit_logs (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, action text not null, resource_id uuid, created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create table idempotency_records (id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id) on delete cascade, request_key uuid not null, fingerprint text not null, resource_id uuid not null, unique(user_id,request_key), created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique(user_id,id));
create index tx_user_date on transactions(user_id,transaction_date desc,id);
create index tx_user_category on transactions(user_id,category_id,transaction_date);
create index tx_user_wallet on transactions(user_id,wallet_id,transaction_date);
create index tx_user_type on transactions(user_id,type,transaction_date);
create index entries_wallet on transaction_entries(user_id,wallet_id);
create index entries_transaction on transaction_entries(transaction_id);
create index contribution_goal on saving_contributions(user_id,saving_goal_id);
create index contribution_wallet on saving_contributions(user_id,wallet_id);
create index occurrence_upcoming on recurring_occurrences(user_id,status,scheduled_date);
create index rules_due on recurring_transactions(next_date) where not paused;
create index notification_unread on notifications(user_id,is_read,created_at desc);
create view wallet_balances as select w.*,
 coalesce((select sum(e.signed_amount) from transaction_entries e where e.wallet_id=w.id),0) balance,
 coalesce((select sum(c.signed_amount) from saving_contributions c where c.wallet_id=w.id),0) reserved from wallets w;
create view goal_balances as select g.*,coalesce((select sum(c.signed_amount) from saving_contributions c where c.saving_goal_id=g.id),0) allocated from saving_goals g;
create function converted(v numeric, src varchar, dest varchar, rate numeric) returns numeric
language sql immutable as $$ select case when src=dest or v=0 then v when src='USD' then round(v*rate,4) else round(v/nullif(rate,0),4) end $$;
-- A missing historical rate makes the entire converted sum unavailable.
create view financial_activity as select t.*,
 case when t.type='INCOME' then t.amount when t.type='REFUND' and p.type='INCOME' then -t.amount else 0 end income,
 case when t.type in ('EXPENSE','FEE') then t.amount when t.type='REFUND' and p.type='EXPENSE' then -t.amount else 0 end expense
 from transactions t left join transactions p on t.parent_id=p.id where t.status='POSTED';

