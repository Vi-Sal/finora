# Finora Bot — implementation plan

Source requirements: `docs/telegram-features.text`. Reviewed 2026-11-29.

## Reusable functionality

| Need | Existing code reused |
| --- | --- |
| Income, expense, transfer, fee, delete with balance checks and idempotency | `transaction/Ledger` (`post`, `delete`) |
| Wallet balances, reservations | `wallet_balances` view, `wallet/Wallets` |
| Saving contributions and withdrawals | `saving/Savings.allocate` (via controller bean under a trusted actor) |
| Budgets usage, remaining, daily allowance | `budget/Budgets.QUERY` |
| Dashboard totals, safe-to-spend, insights, categories | `dashboard/Reports` |
| Recurring occurrences, confirm, skip | `recurring/Recurrence.confirm`, `recurring_occurrences` |
| Finora notifications (budget, goal, bills) | `notifications` table, `notification/*` |
| User identity in services | `Db.user()` — satisfied by running Telegram work as the linked user (`TelegramActor`) |

## Design decisions

- **Trusted actor**: each Telegram update is handled inside a security context holding the linked user's `FinoraPrincipal`, so every existing ownership check and `Db.user()` call applies unchanged. No Telegram-specific financial SQL.
- **Transaction source**: new nullable `transactions.source` (`WEB`, `TELEGRAM`, `MOBILE`, `IMPORT`, `RECURRING`). Historical rows: `RECURRING` where `recurring_id` is set, otherwise left `NULL` (unknown — not mislabelled).
- **Durable inbox/outbox** in PostgreSQL with unique `(bot_identity, update_id)`, leases, retries and startup recovery.
- **Pending actions** with short opaque codes in `callback_data`, versioned and single-use; confirmation posts with the action's own idempotency key, so repeated taps or redelivered updates return the existing result.
- **Webhook in production; long polling only for local development** (`TELEGRAM_MODE=polling`, refused in the `prod` profile and when a webhook is already registered).
- **Linking** uses the existing signed-in Finora session (password or Google) and requires web approval.
- Edits from Telegram open Finora Web; deletes use the audited permanent delete adopted on 2026-11-29 (`audit_logs.details` keeps the removed version).

## Scope and priority

| Stage | Scope | Status target |
| --- | --- | --- |
| 1 Foundation | Properties, API client, webhook verification, migrations, inbox/outbox, linking, permissions, web settings page, command registry | Implement now |
| 2 Core bot | Menu, help, NL parser (English + Khmer), expense/income drafts, wallet/category/date selection, confirmation, source tracking, history | Implement now |
| 3 Companion | Wallets, transfers, delete/undo, goals with contributions/withdrawals, budgets, safe-to-spend, dashboard/reports, bills/recurring/calendar | Implement now |
| 4 Notifications | Delivery of Finora alerts, opt-in daily/weekly/monthly summaries, quiet hours, outbox retries, protected scheduler endpoint | Implement now |
| 5 OCR / voice | Provider interfaces only; no free provider fits Render's memory | DISABLED (blocked on provider) |
| 6 Wrapped, chart images, AI, Mini App | Deferred; text reports cover summaries | NOT STARTED |

## Blockers

- Public HTTPS URL for the production webhook (Render deployment) — local testing uses polling.
- OCR, speech-to-text and AI providers: none configured; paid services need approval.
- The bot token was pasted in `docs/telegram-features.text` and this chat: it was moved to `.env` and redacted; **rotate it in BotFather** before production.
