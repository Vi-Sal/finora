alter table saving_goals add column linked_wallet_id uuid,
 add constraint saving_goal_linked_wallet foreign key(user_id,linked_wallet_id) references wallets(user_id,id);
alter table saving_goals add column cover text check(cover is null or cover='glacier');
create or replace view goal_balances as select g.id,g.user_id,g.name,g.description,g.icon,g.priority,g.currency,g.target_amount,g.target_date,g.planned_amount,g.frequency,g.status,g.created_at,g.updated_at,
 coalesce((select sum(c.signed_amount) from saving_contributions c where c.saving_goal_id=g.id),0) allocated,g.linked_wallet_id,g.cover from saving_goals g;
