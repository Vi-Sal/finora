-- Finora 2.1: administrator-defined global income/expense categories.
-- Additive only. A global category is a template; every USER account gets its own linked copy in
-- `categories` (global_category_id), so transactions, budgets and recurring payments keep their
-- owner-qualified composite foreign keys (user_id, category_id) unchanged. Categories carry no
-- money: nothing here touches the ledger.
create table global_categories (
 id uuid primary key default gen_random_uuid(),
 name varchar(100) not null check (length(trim(name)) > 0),
 type text not null check (type in ('INCOME','EXPENSE')),
 icon text not null default 'Tag',
 color text not null default '#2563EB' check (color ~ '^#[0-9a-fA-F]{6}$'),
 archived boolean not null default false,
 created_by uuid references users(id) on delete set null,
 version bigint not null default 0,
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now()
);
create unique index global_categories_type_name on global_categories(type, lower(name));

alter table categories add column global_category_id uuid references global_categories(id);
create unique index categories_user_global on categories(user_id, global_category_id)
 where global_category_id is not null;

insert into permissions(code,name,module) values
 ('CATEGORY_GLOBAL_MANAGE','Manage global income and expense categories','ADMIN');
insert into role_permissions(role_id,permission_id)
 select 2,id from permissions where code='CATEGORY_GLOBAL_MANAGE';
insert into menus(code,label,label_key,icon,path,group_code,display_order,required_permission) values
 ('ADMIN_GLOBAL_CATEGORIES','Global Categories','menu.admin.categories','tags','/admin/categories','MANAGEMENT',5,'CATEGORY_GLOBAL_MANAGE');
insert into role_menus(role_id,menu_id) select 2,id from menus where code='ADMIN_GLOBAL_CATEGORIES';
