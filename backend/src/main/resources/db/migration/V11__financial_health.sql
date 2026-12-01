insert into permissions(code,name,module) values
 ('FINANCIAL_HEALTH_VIEW_OWN','View financial health','PERSONAL'),
 ('FINANCIAL_HEALTH_HISTORY_VIEW_OWN','View financial health history','PERSONAL'),
 ('FINANCIAL_HEALTH_SIMULATE_OWN','Simulate financial health','PERSONAL'),
 ('FINANCIAL_HEALTH_SETTINGS_MANAGE_OWN','Manage financial health settings','PERSONAL'),
 ('FINANCIAL_HEALTH_REPORT_EXPORT_OWN','Export financial health reports','PERSONAL'),
 ('FINANCIAL_HEALTH_RECALCULATE_OWN','Recalculate financial health','PERSONAL'),
 ('FINANCIAL_HEALTH_AGGREGATE_VIEW','View aggregate financial health','ADMIN');
insert into role_permissions(role_id,permission_id)
 select case when module='ADMIN' then 2 else 1 end,id from permissions where code like 'FINANCIAL_HEALTH_%';
insert into menus(code,label,label_key,icon,path,group_code,display_order,required_permission) values
 ('FINANCIAL_HEALTH','Financial Health','menu.financialHealth','heart-pulse','/financial-health','FINANCE',9,'FINANCIAL_HEALTH_VIEW_OWN'),
 ('ADMIN_FINANCIAL_HEALTH','Financial Health','menu.financialHealth','heart-pulse','/admin/financial-health','MANAGEMENT',4,'FINANCIAL_HEALTH_AGGREGATE_VIEW');
insert into role_menus(role_id,menu_id) select case when code='ADMIN_FINANCIAL_HEALTH' then 2 else 1 end,id from menus where code in ('FINANCIAL_HEALTH','ADMIN_FINANCIAL_HEALTH');

create table financial_health_settings (
 user_id uuid primary key references users(id) on delete cascade,
 currency currency_code not null,
 emergency_confirmed boolean not null default false,
 obligations_confirmed boolean not null default false,
 target_months numeric(7,2) not null default 6 check(target_months between 1 and 60),
 monthly_contribution money_value check(monthly_contribution>=0),
 debt_status text not null default 'UNKNOWN' check(debt_status in ('UNKNOWN','NONE','DECLARED')),
 debt_payment money_value check(debt_payment>=0),
 debt_currency currency_code,
 weekly boolean not null default false,
 monthly boolean not null default false
);
create table financial_health_wallets (
 user_id uuid references financial_health_settings on delete cascade, wallet_id uuid,
 primary key(user_id,wallet_id), foreign key(user_id,wallet_id) references wallets(user_id,id)
);
create table financial_health_goals (
 user_id uuid references financial_health_settings on delete cascade, goal_id uuid,
 primary key(user_id,goal_id), foreign key(user_id,goal_id) references saving_goals(user_id,id)
);
create table financial_health_essentials (
 user_id uuid references financial_health_settings on delete cascade, category_id uuid,
 primary key(user_id,category_id), foreign key(user_id,category_id) references categories(user_id,id)
);
create table financial_health_reviews (
 user_id uuid references users on delete cascade, period_end date, complete boolean not null,
 obligations_reviewed boolean not null, savings_reviewed boolean not null, reviewed_at timestamptz not null default now(),
 primary key(user_id,period_end)
);
create table financial_health_state (
 user_id uuid primary key references users on delete cascade, due_at timestamptz not null default now(),
 calculated_at timestamptz, local_day date, result jsonb
);
create index financial_health_due on financial_health_state(due_at);
create table financial_health_scores (
 user_id uuid references users on delete cascade, day date, kind text check(kind in ('DAILY','MONTHLY')),
 period_end date not null, currency currency_code not null, version text not null,
 score integer check(score between 0 and 100), coverage integer not null check(coverage between 0 and 100),
 status text not null, result jsonb not null, primary key(user_id,day,kind)
);
create index financial_health_scores_cohort on financial_health_scores(kind,day,version,currency);
create table financial_health_dismissals (
 user_id uuid references users on delete cascade, code text, dismissed_at timestamptz not null default now(), primary key(user_id,code)
);
create table financial_health_milestones (
 user_id uuid references users on delete cascade, code text, achieved_at timestamptz not null default now(), primary key(user_id,code)
);
