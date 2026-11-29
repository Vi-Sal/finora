# Existing-user migration (Finora 1.7)

## Assessment (Supabase, 2026-11-29, read-only)

| Accounts | Google sign-in | Password | Telegram linked | Data |
| --- | --- | --- | --- | --- |
| 1 | 0 | 1 (BCrypt, created through the old email one-time password) | 0 | 1 wallet, 9 transactions |

No account uses Google, so Google sign-in was removed outright. The one existing account has a password, which is enough to prove ownership. Email isn't needed for migration, so email delivery was removed too.

## Mechanism

1. `V9__native_telegram_auth.sql` sets `auth_migration_required = true` for every active account that existed at deploy time. Nothing is deleted.
2. The user signs in with their current username (or old username) and password. `/auth/me` returns `migration_required: true`, and `PasswordChangeGate` blocks every financial API with 403.
3. The web app shows **Upgrade your account**:
   - The user chooses any available native username (it doesn't need to match Telegram).
   - They open the `mig_` deep link and confirm in the bot, which checks that the Telegram account isn't linked to another Finora account.
   - They enter the six-digit code (purpose `ACCOUNT_MIGRATION`) and set a new password of 15 or more characters.
4. Completion updates the **same `users` row**:
   - username and normalised username
   - Argon2id password hash
   - `auth_migration_required = false`
   - the Telegram link is created
   - recovery codes are issued
   - every older session is revoked, and a new one is started

   Wallets, transactions, goals, budgets, categories, recurring payments, preferences and history are never touched.

Accounts are never merged automatically on name, username, email or phone.

## Cleanup (after every account has migrated, with approval)

Check `select count(*) from finora.users where auth_migration_required`. Once it's 0, a later approved migration can drop the legacy columns:
- `google_sub`
- `email`
- `otp_hash`
- `otp_expires_at`
- the `users_identity_present` constraint

Then remove the `/auth/migration/*` endpoints and `Registration.migrationInit`. Until then, the columns are unused and harmless.
