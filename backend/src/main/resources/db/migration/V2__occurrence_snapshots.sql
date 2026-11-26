alter table recurring_occurrences
 add column title varchar(160) not null,
 add column type text not null check(type in ('INCOME','EXPENSE')),
 add column amount money_value not null check(amount>0),
 add column wallet_id uuid not null,
 add column category_id uuid not null,
 add foreign key(user_id,wallet_id) references wallets(user_id,id),
 add foreign key(user_id,category_id) references categories(user_id,id);
create index rules_owner on recurring_transactions(user_id,paused);
