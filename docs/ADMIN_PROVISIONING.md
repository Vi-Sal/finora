# Administrator provisioning

There is exactly one administrator. There is no API to create or replace one, and the console can't promote anyone.

## Recommended: a dedicated account

1. Register a new account normally (Create an account → Telegram → code → password). Use the Telegram account the administrator will keep, and don't record any finances in it.
2. Find its UUID. In Supabase: `select id, username from finora.users where username = '<name>';`
3. Set these on Render and redeploy:
   ```
   FINORA_ADMIN_BOOTSTRAP_ENABLED=true
   FINORA_ADMIN_BOOTSTRAP_USER_ID=<uuid>
   ```
4. The startup log reports one sanitized outcome, such as `account promoted to ADMIN`. Then set `FINORA_ADMIN_BOOTSTRAP_ENABLED=false` (or delete both variables) and redeploy.

## What the bootstrap checks

It runs at startup in one transaction, and the single-admin index rejects any concurrent second promotion. It checks that:
- the account exists by UUID, never by username
- the account is ACTIVE
- it has a native password and no pending account upgrade
- it has a verified Telegram link (needed for sign-in codes)
- no other administrator exists

An account with wallets or transactions is refused unless `FINORA_ADMIN_BOOTSTRAP_ALLOW_FINANCIAL_DATA=true`. Promotion keeps those records untouched, but they're inaccessible while the account is ADMIN, because the roles are mutually exclusive. To use them again, the role would have to be changed back by database maintenance.

Promotion ends the account's existing sessions, so its next sign-in uses the password plus Telegram code, and writes an `ADMIN_PROVISIONED` audit entry.

## Shared Telegram (owner decision)

The administrator may receive its sign-in codes in the private chat of a Telegram account that stays linked to the owner's personal account. `users.admin_telegram_chat_id` holds that chat ID, copied from the personal account's verified link. It's used only to deliver admin codes and notices: the Telegram identity and all bot features stay with the personal account.

## Replacing the administrator

This is a deliberate maintenance step that needs explicit approval:
1. Back up the database.
2. In one transaction: `update finora.user_roles set role_id=1 where role_id=2;`
3. Run the bootstrap for the new account.
