# Finora Bot — database (Flyway V8, non-destructive)

| Table | Purpose |
| --- | --- |
| `transactions.source` (new nullable column) | WEB, TELEGRAM, MOBILE, IMPORT, RECURRING. Existing rows: RECURRING where `recurring_id` is set, otherwise NULL (unknown, not guessed). |
| `telegram_accounts` | Link between a Finora user and a Telegram user/chat (BIGINT ids); status CONNECTED/DISCONNECTED/BLOCKED; unique live link per side |
| `telegram_link_tokens` | Hashed single-use linking tokens with pending Telegram identity and approval window |
| `telegram_preferences` | Language, default wallets, privacy, summaries, alert toggles, quiet hours |
| `telegram_permissions` | Per-permission overrides of the defaults |
| `telegram_conversations` | One active guided flow per account, expiring |
| `telegram_pending_actions` | Drafts awaiting confirmation: code, version, idempotency key, result |
| `telegram_updates` | Durable inbox, unique `(bot_identity, telegram_update_id)` |
| `telegram_outbox` | Outgoing messages with dedupe key, retries, delivery status |
| `telegram_notification_deliveries` | Finora notifications already forwarded |
| `telegram_category_aliases`, `telegram_wallet_aliases` | Optional user-approved keywords (used by the parser) |

Retention: inbox payloads are cleared after processing and rows deleted after 30 days; outbox payloads are redacted after delivery. Ledger and audit records are unaffected.
