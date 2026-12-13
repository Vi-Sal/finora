-- Finora 2.1: the default categories every account has been created with since 1.0 become global
-- categories, so the administrator can see and manage them in the console. Non-destructive:
-- it inserts templates (created_by null = built-in) and fills the new nullable link column on
-- matching user categories (same type and exact name). No category is renamed, archived or
-- deleted, and no transaction is touched.
insert into global_categories(name,type,color)
select v.name, v.type, v.color
from (values
 ('Salary','INCOME','#3485ef'),('Overtime','INCOME','#38bdf8'),('Bonus','INCOME','#a78bfa'),
 ('Freelance','INCOME','#f59e0b'),('Business income','INCOME','#34bca2'),('Interest','INCOME','#fb7185'),
 ('Investment income','INCOME','#3485ef'),('Gifts','INCOME','#38bdf8'),('Other income','INCOME','#a78bfa'),
 ('Food & dining','EXPENSE','#3485ef'),('Transportation','EXPENSE','#38bdf8'),('Fuel','EXPENSE','#a78bfa'),
 ('Shopping','EXPENSE','#f59e0b'),('Family support','EXPENSE','#34bca2'),('Housing','EXPENSE','#fb7185'),
 ('Electricity','EXPENSE','#3485ef'),('Water','EXPENSE','#38bdf8'),('Internet','EXPENSE','#a78bfa'),
 ('Mobile top-up','EXPENSE','#f59e0b'),('Entertainment','EXPENSE','#34bca2'),('Education','EXPENSE','#fb7185'),
 ('Healthcare','EXPENSE','#3485ef'),('Subscriptions','EXPENSE','#38bdf8'),('Travel','EXPENSE','#a78bfa'),
 ('Gifts','EXPENSE','#f59e0b'),('Other expenses','EXPENSE','#34bca2')
) as v(name,type,color)
on conflict do nothing;

update categories c set global_category_id = g.id
from global_categories g
where c.global_category_id is null and c.type = g.type and c.name = g.name;
