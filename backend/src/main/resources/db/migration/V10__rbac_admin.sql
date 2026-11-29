-- Finora 1.8: database-driven RBAC, dynamic menus, account status metadata, admin audit log.
-- Non-destructive: new tables, new nullable columns, seeds and indexes only. Every existing account
-- receives the USER role; nobody becomes ADMIN here (see docs/ADMIN_PROVISIONING.md).

-- ---------------------------------------------------------------- roles and permissions
create table roles (
 id smallint primary key,
 code varchar(32) not null unique,
 name varchar(80) not null,
 description text,
 status varchar(16) not null default 'ACTIVE' check (status in ('ACTIVE','DISABLED')),
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
insert into roles(id,code,name,description) values
 (1,'USER','User','Personal finance account (default for every registration)'),
 (2,'ADMIN','Administrator','Single platform administrator: user management and read-only analytics');

create table permissions (
 id smallserial primary key,
 code varchar(64) not null unique,
 name varchar(120) not null,
 description text,
 module varchar(32) not null,
 status varchar(16) not null default 'ACTIVE' check (status in ('ACTIVE','DISABLED')),
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
insert into permissions(code,name,module) values
 ('PERSONAL_DASHBOARD_VIEW','View personal dashboard','PERSONAL'),
 ('WALLET_VIEW_OWN','View own wallets','PERSONAL'),
 ('WALLET_CREATE_OWN','Create own wallets','PERSONAL'),
 ('WALLET_UPDATE_OWN','Update own wallets','PERSONAL'),
 ('WALLET_DELETE_OWN','Delete own wallets','PERSONAL'),
 ('TRANSACTION_VIEW_OWN','View own transactions','PERSONAL'),
 ('TRANSACTION_CREATE_OWN','Create own transactions','PERSONAL'),
 ('TRANSACTION_UPDATE_OWN','Update own transactions','PERSONAL'),
 ('TRANSACTION_DELETE_OWN','Delete own transactions','PERSONAL'),
 ('BUDGET_VIEW_OWN','View own budgets','PERSONAL'),
 ('BUDGET_MANAGE_OWN','Manage own budgets','PERSONAL'),
 ('SAVINGS_VIEW_OWN','View own savings goals','PERSONAL'),
 ('SAVINGS_MANAGE_OWN','Manage own savings goals','PERSONAL'),
 ('CATEGORY_MANAGE_OWN','Manage own categories','PERSONAL'),
 ('RECURRING_MANAGE_OWN','Manage own recurring payments','PERSONAL'),
 ('PERSONAL_REPORT_VIEW','View own reports','PERSONAL'),
 ('PERSONAL_REPORT_EXPORT','Export own reports','PERSONAL'),
 ('TELEGRAM_MANAGE_OWN','Manage own Telegram connection','PERSONAL'),
 ('PROFILE_MANAGE_OWN','Manage own profile','ACCOUNT'),
 ('SESSION_MANAGE_OWN','Manage own sessions','ACCOUNT'),
 ('ADMIN_DASHBOARD_VIEW','View administrator dashboard','ADMIN'),
 ('USER_LIST','List users','ADMIN'),
 ('USER_VIEW','View a user','ADMIN'),
 ('USER_UPDATE','Edit permitted user profile fields','ADMIN'),
 ('USER_STATUS_UPDATE','Change account status','ADMIN'),
 ('USER_SUSPEND','Suspend accounts','ADMIN'),
 ('USER_ACTIVATE','Reactivate accounts','ADMIN'),
 ('USER_SOFT_DELETE','Soft-delete accounts','ADMIN'),
 ('USER_RESTORE','Restore soft-deleted accounts','ADMIN'),
 ('USER_PASSWORD_RESET_REQUEST','Ask a user to reset their password through Telegram','ADMIN'),
 ('USER_SESSION_REVOKE','Revoke user sessions','ADMIN'),
 ('FINANCE_ANALYTICS_VIEW','View platform financial analytics (read-only)','ADMIN'),
 ('FINANCE_USER_SUMMARY_VIEW','View a user''s financial summary (read-only, audited)','ADMIN'),
 ('FINANCE_RANKINGS_VIEW','View financial rankings (read-only, audited)','ADMIN'),
 ('PLATFORM_ANALYTICS_VIEW','View platform growth analytics','ADMIN'),
 ('ADMIN_AUDIT_VIEW','View administrator audit log','ADMIN'),
 ('TELEGRAM_STATISTICS_VIEW','View Telegram integration statistics','ADMIN'),
 ('SYSTEM_HEALTH_VIEW','View sanitized system health','ADMIN'),
 ('ADMIN_PROFILE_MANAGE_OWN','Manage own administrator profile','ACCOUNT'),
 ('ADMIN_SESSION_MANAGE_OWN','Manage own administrator sessions','ACCOUNT');

create table role_permissions (
 role_id smallint not null references roles(id),
 permission_id smallint not null references permissions(id),
 created_at timestamptz not null default now(),
 primary key (role_id, permission_id)
);
-- USER: personal permissions only. ADMIN: administration permissions only (no financial writes).
insert into role_permissions(role_id,permission_id)
 select 1,id from permissions where module in ('PERSONAL') or code in ('PROFILE_MANAGE_OWN','SESSION_MANAGE_OWN');
insert into role_permissions(role_id,permission_id)
 select 2,id from permissions where module='ADMIN' or code in ('ADMIN_PROFILE_MANAGE_OWN','ADMIN_SESSION_MANAGE_OWN');

-- ---------------------------------------------------------------- role assignments
-- Mutually exclusive roles: exactly one row per user.
create table user_roles (
 id uuid primary key default gen_random_uuid(),
 user_id uuid not null unique references users(id) on delete cascade,
 role_id smallint not null references roles(id),
 assigned_at timestamptz not null default now(),
 assigned_by uuid
);
create index user_roles_role on user_roles(role_id);
-- Single administrator, enforced by the database (also against concurrent provisioning).
create unique index user_roles_single_admin on user_roles((true)) where role_id = 2;

-- Every existing account is a normal user (idempotent).
insert into user_roles(user_id,role_id) select id,1 from users on conflict (user_id) do nothing;

-- Every new account is a USER in the same transaction as its creation (the registration service
-- also assigns it explicitly). Promotion is a separate, controlled update of this row.
create function assign_default_role() returns trigger language plpgsql as $$
begin
  insert into user_roles(user_id,role_id) values (new.id,1) on conflict (user_id) do nothing;
  return new;
end $$;
create trigger users_default_role after insert on users for each row execute function assign_default_role();

-- ---------------------------------------------------------------- menus
create table menus (
 id smallserial primary key,
 code varchar(48) not null unique,
 label varchar(80) not null,
 label_key varchar(80),
 description text,
 icon varchar(48) not null,
 path varchar(120) not null check (path like '/%'),
 parent_id smallint references menus(id),
 group_code varchar(32) not null,
 display_order int not null,
 required_permission varchar(64) references permissions(code),
 visible boolean not null default true,
 status varchar(16) not null default 'ACTIVE' check (status in ('ACTIVE','DISABLED')),
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
insert into menus(code,label,label_key,icon,path,group_code,display_order,required_permission) values
 ('DASHBOARD','Dashboard','menu.dashboard','house','/dashboard','PERSONAL',1,'PERSONAL_DASHBOARD_VIEW'),
 ('TRANSACTIONS','Transactions','menu.transactions','arrow-left-right','/transactions','FINANCE',2,'TRANSACTION_VIEW_OWN'),
 ('WALLETS','Wallets','menu.wallets','wallet','/wallets','FINANCE',3,'WALLET_VIEW_OWN'),
 ('BUDGETS','Budgets','menu.budgets','chart-pie','/budgets','FINANCE',4,'BUDGET_VIEW_OWN'),
 ('SAVINGS','Savings','menu.savings','target','/savings','FINANCE',5,'SAVINGS_VIEW_OWN'),
 ('RECURRING','Recurring','menu.recurring','repeat','/recurring','FINANCE',6,'RECURRING_MANAGE_OWN'),
 ('CALENDAR','Calendar','menu.calendar','calendar-days','/calendar','FINANCE',7,'PERSONAL_REPORT_VIEW'),
 ('ANALYTICS','Analytics','menu.analytics','chart-column','/analytics','FINANCE',8,'PERSONAL_REPORT_VIEW'),
 ('SETTINGS','Settings','menu.settings','settings','/settings','ACCOUNT',9,'PROFILE_MANAGE_OWN'),
 ('ADMIN_DASHBOARD','Dashboard','menu.admin.dashboard','layout-dashboard','/admin/dashboard','MANAGEMENT',1,'ADMIN_DASHBOARD_VIEW'),
 ('USER_MANAGEMENT','User Management','menu.admin.users','users','/admin/users','MANAGEMENT',2,'USER_LIST'),
 ('FINANCIAL_ANALYTICS','Financial Analytics','menu.admin.analytics','chart-no-axes-combined','/admin/analytics','MANAGEMENT',3,'FINANCE_ANALYTICS_VIEW'),
 ('AUDIT_LOGS','Activity Logs','menu.admin.audit','scroll-text','/admin/audit-logs','MONITORING',4,'ADMIN_AUDIT_VIEW'),
 ('TELEGRAM_MANAGEMENT','Telegram','menu.admin.telegram','send','/admin/telegram','MONITORING',5,'TELEGRAM_STATISTICS_VIEW'),
 ('SYSTEM_HEALTH','System Health','menu.admin.system','activity','/admin/system','MONITORING',6,'SYSTEM_HEALTH_VIEW'),
 ('ADMIN_SETTINGS','Settings','menu.admin.settings','settings','/admin/settings','ACCOUNT',7,'ADMIN_PROFILE_MANAGE_OWN'),
 ('ADMIN_SECURITY','Security','menu.admin.security','shield-check','/admin/security','ACCOUNT',8,'ADMIN_SESSION_MANAGE_OWN');

create table role_menus (
 role_id smallint not null references roles(id),
 menu_id smallint not null references menus(id),
 created_at timestamptz not null default now(),
 primary key (role_id, menu_id)
);
insert into role_menus(role_id,menu_id) select 1,id from menus where code not like 'ADMIN\_%' escape '\' and code not in ('USER_MANAGEMENT','FINANCIAL_ANALYTICS','AUDIT_LOGS','TELEGRAM_MANAGEMENT','SYSTEM_HEALTH');
insert into role_menus(role_id,menu_id) select 2,id from menus where code like 'ADMIN\_%' escape '\' or code in ('USER_MANAGEMENT','FINANCIAL_ANALYTICS','AUDIT_LOGS','TELEGRAM_MANAGEMENT','SYSTEM_HEALTH');

-- ---------------------------------------------------------------- account status metadata
-- users.status already exists ('ACTIVE'); 1.8 adds SUSPENDED and DELETED (logical deletion).
alter table users
 add column status_reason varchar(300),
 add column status_changed_at timestamptz,
 add column status_changed_by uuid,
 add column deleted_at timestamptz,
 add column deleted_by uuid,
 add column version int not null default 0,
 add constraint users_status_known check (status in ('PENDING','ACTIVE','SUSPENDED','DELETED'));
create index users_status on users(status);
-- The administrator may receive sign-in codes in the private chat of a Telegram account that stays
-- linked to the owner's personal account (one Telegram identity per personal account).
alter table users add column admin_telegram_chat_id bigint;
create index users_created on users(created_at);

-- Admin sessions: verified by Telegram code at sign-in; step-up for sensitive actions.
alter table auth_sessions
 add column admin_verified_at timestamptz,
 add column step_up_at timestamptz;

-- Admin sign-in and step-up codes reuse the one-time-code service.
alter table auth_otp_challenges drop constraint auth_otp_challenges_purpose_check;
alter table auth_otp_challenges add constraint auth_otp_challenges_purpose_check check (purpose in
 ('REGISTRATION','PASSWORD_RESET','ACCOUNT_MIGRATION','TELEGRAM_RELINK','SENSITIVE_ACTION','ADMIN_LOGIN'));

-- ---------------------------------------------------------------- administrator-initiated resets
create table admin_password_resets (
 id uuid primary key default gen_random_uuid(),
 target_user_id uuid not null,
 requested_by uuid not null,
 reason varchar(300) not null,
 status varchar(24) not null default 'REQUESTED' check (status in ('REQUESTED','NOTIFICATION_SENT','COMPLETED','EXPIRED','DELIVERY_FAILED')),
 expires_at timestamptz not null,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
create index admin_password_resets_target on admin_password_resets(target_user_id, created_at desc);

-- ---------------------------------------------------------------- administrator audit log (append-only)
-- No foreign keys to users: the trail must outlive any account.
create table admin_audit_logs (
 id uuid primary key default gen_random_uuid(),
 actor_user_id uuid,
 target_user_id uuid,
 action varchar(64) not null,
 module varchar(32) not null,
 resource_type varchar(32),
 resource_id varchar(64),
 reason varchar(300),
 before_value jsonb,
 after_value jsonb,
 result varchar(16) not null default 'SUCCESS' check (result in ('SUCCESS','FAILURE','DENIED')),
 request_id varchar(64),
 created_at timestamptz not null default now()
);
create index admin_audit_created on admin_audit_logs(created_at desc);
create index admin_audit_actor on admin_audit_logs(actor_user_id, created_at desc);
create index admin_audit_target on admin_audit_logs(target_user_id, created_at desc);
create function admin_audit_append_only() returns trigger language plpgsql as $$
begin raise exception 'admin_audit_logs is append-only'; end $$;
create trigger admin_audit_no_change before update or delete on admin_audit_logs
 for each row execute function admin_audit_append_only();

-- ---------------------------------------------------------------- analytics indexes
create index transactions_date_currency on transactions(transaction_date, currency) where status='POSTED';
create index audit_logs_action_created on audit_logs(action, created_at);
