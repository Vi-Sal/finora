# Database migrations

Flyway owns the `finora` schema (`backend/src/main/resources/db/migration`). The rules:
- Never edit an applied file.
- Changes are additive and non-destructive: no drops, no truncates, no resets.
- Hibernate only validates the schema.

| Version | Purpose |
| --- | --- |
| V1 | Financial schema (users, wallets, ledger, goals, budgets, recurring, rates) |
| V2–V4 | Views, receipt cleanup queue, follow-ups |
| V5 | Password sign-in columns on `users` |
| V6 | `auth_sessions` (JWT session rows) |
| V7 | `audit_logs.details` before-snapshots |
| V8 | Telegram integration: `transactions.source`, `telegram_*` tables |
| **V9** | **Finora 1.7 native auth.** On `users`: `normalized_username` (unique), `phone_number` (E.164), `phone_number_source`, `phone_number_shared_at`, `auth_migration_required` (set true for existing accounts), and `email` made nullable. On `telegram_accounts`: `last_name`, `language_code`, `verified_at`. New tables: `auth_registrations`, `auth_otp_challenges`, `auth_recovery_codes` (no longer used since recovery codes were removed; kept, nothing is dropped), `auth_rate_limits`. |

| **V10** | **Finora 1.8 RBAC and administration.** Tables: `roles`, `permissions`, `role_permissions`, `user_roles` (with the single-admin unique index and a default-USER trigger; existing users become USER), `menus`, `role_menus`, `admin_password_resets`, and the append-only `admin_audit_logs`. On `users`: status metadata (`status_reason`, `status_changed_*`, `deleted_at`, `deleted_by`, `version`) and a status check. On `auth_sessions`: `admin_verified_at` and `step_up_at`. The one-time-code purpose check gains ADMIN_LOGIN. Adds analytics indexes. |

V9 doesn't remove anything. The legacy columns (`google_sub`, `email`, `otp_hash`, `otp_expires_at`) stay until the cleanup described in `AUTHENTICATION_MIGRATION.md`.

V10 is additive. It drops and recreates only the one-time-code purpose check constraint, to add a value; no data is changed. It needs no backfill beyond assigning USER to existing accounts. If a forward fix is ever needed, write a new `V11`. Never edit V10.

V12 (Finora 1.10) is additive: it creates `user_avatars` and adds `users.use_telegram_photo` (default true) and `users.avatar_checked_at`. No backfill; existing linked accounts get their photo from the background sweep within minutes of deploy. Next migration: V13.

Tests run every migration on a disposable Testcontainers PostgreSQL. Never run destructive tests against Supabase.
