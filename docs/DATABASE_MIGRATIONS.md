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

V9 doesn't remove anything. The legacy columns (`google_sub`, `email`, `otp_hash`, `otp_expires_at`) stay until the cleanup described in `AUTHENTICATION_MIGRATION.md`.

Tests run every migration on a disposable Testcontainers PostgreSQL. Never run destructive tests against Supabase.
