-- Edits and deletions rewrite or remove ledger rows; the audit log keeps the previous version.
alter table audit_logs add column details jsonb;
