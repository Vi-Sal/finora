-- Keep private object removals retryable after the owning account is deleted.
create table receipt_deletions (
 id uuid primary key default gen_random_uuid(),
 storage_key text not null unique,
 created_at timestamptz not null default now()
);
create function queue_receipt_removal() returns trigger language plpgsql as $$
begin
 insert into receipt_deletions(storage_key) values(old.storage_key) on conflict do nothing;
 return old;
end $$;
create trigger receipt_removed after delete on transaction_attachments
for each row execute function queue_receipt_removal();
