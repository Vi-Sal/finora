# Finora Bot — architecture

```
Telegram ──webhook (prod) / getUpdates (local)──▶ TelegramWebhook ─▶ TelegramInbox (telegram_updates)
                                                                       │ lease + bounded pool (2), per-chat ordering
                                                                       ▼
                                   TelegramBot (registry, parser, drafts) ── TelegramActor (runs as linked user, source=TELEGRAM)
                                                                       │            │
                                                                       │            ▼
                                                                       │   Ledger · Savings · Recurrence · Reports · Budgets (shared services)
                                                                       ▼
                                                       TelegramOutbox (telegram_outbox) ─▶ TelegramApi (RestClient)
```

- Package `com.finora.telegram`: `TelegramProperties`, `TelegramApi`, `TelegramWebhook`, `TelegramInbox`, `TelegramOutbox`, `TelegramBot`, `TransactionTextParser`, `TelegramStore`, `TelegramLinks` (web API), `TelegramNotifier`, `TelegramAdmin`, `TelegramActor`, `TelegramText` + `resources/telegram/messages_{en,km}.properties`.
- **No Telegram-specific financial SQL.** Mutations call the same `Ledger.post/delete`, `Savings.add/release` and `Recurrence.confirm` as the web, inside a security context for the linked user, so ownership checks, balance validation, locking and idempotency are identical. `transactions.source` records `TELEGRAM`.
- **Confirmation**: drafts live in `telegram_pending_actions` with a short random code, a version and an idempotency key. Confirm locks the row, re-checks status, expiry, version and permission, runs the service with the draft's key and marks it completed in one database transaction. Repeated taps and redelivered updates return the existing result.
- **Inbox**: unique `(bot_identity, update_id)`; stored before 200 OK; lease 2 min; retries with backoff (5); recovery every 15 s and at startup; payload removed when processed; rows older than 30 days deleted.
- **Outbox**: every outgoing call; delivered after commit, ordered by creation; 429 `retry_after`, exponential backoff, permanent errors not retried; 403 marks the account BLOCKED; payload redacted after delivery.
- **Notifications**: `TelegramNotifier` every minute (and `POST /api/v1/internal/telegram/notifications/process-due`) forwards new Finora alerts and opt-in daily/weekly/monthly summaries; dedupe keys and `telegram_notification_deliveries` prevent duplicates; quiet hours delay delivery.
