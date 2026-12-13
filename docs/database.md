# PostgreSQL schema

Flyway owns the dedicated `finora` schema. Four migrations define 18 application tables plus one operational receipt-cleanup queue. Flyway also maintains its own history table. Projections use the `wallet_balances`, `goal_balances` and `financial_activity` views.

```mermaid
erDiagram
    USERS ||--|| USER_PREFERENCES : configures
    USERS ||--o{ WALLETS : owns
    USERS ||--o{ CATEGORIES : defines
    WALLETS ||--o{ TRANSACTION_ENTRIES : receives
    TRANSACTIONS ||--|{ TRANSACTION_ENTRIES : posts
    CATEGORIES o|--o{ TRANSACTIONS : classifies
    TRANSACTIONS ||--o{ TRANSACTION_TAGS : labels
    TAGS ||--o{ TRANSACTION_TAGS : applies
    TRANSACTIONS ||--o{ TRANSACTION_ATTACHMENTS : stores
    CATEGORIES o|--o{ BUDGETS : limits
    SAVING_GOALS ||--o{ SAVING_CONTRIBUTIONS : reserves
    WALLETS ||--o{ SAVING_CONTRIBUTIONS : funds
    RECURRING_TRANSACTIONS ||--o{ RECURRING_OCCURRENCES : schedules
    TRANSACTIONS o|--o| RECURRING_OCCURRENCES : confirms
    USERS ||--o{ EXCHANGE_RATES : configures
    USERS ||--o{ NOTIFICATIONS : receives
    USERS ||--o{ AUDIT_LOGS : records
    USERS ||--o{ IDEMPOTENCY_RECORDS : deduplicates
```

| Table | Primary responsibility |
| --- | --- |
| users | Internal UUID, unique Google subject, identity metadata and access status. |
| user_preferences | One row per user with timezone, base currency, default wallet, appearance, privacy and planning preferences. |
| wallets | Manual accounts, currency, classification, inclusion, order and archive state. |
| categories | Owner-scoped income and expense classifications, icons, colors and favorites. |
| transactions | Posted/reversed movement headers, actual dates, original currency and optional destination, rate snapshots, recurring, fee and refund relationships. |
| transaction_entries | Signed, append-only application ledger movements per wallet and transaction. |
| transaction_tags, tags | User-owned labels and membership relationships. |
| transaction_attachments | Private provider object key, owner, file type, byte size and transaction. |
| budgets | Overall/category limits, explicit date span, warning threshold and rollover preference. |
| saving_goals | Target, schedule, status, priority, preferred wallet and optional cover. |
| saving_contributions | Signed allocation history by goal and actual funding wallet. |
| recurring_transactions | Rule definition, anchor, processing cursor, frequency and automatic-post opt-in. |
| recurring_occurrences | Unique scheduled dates, immutable posting inputs, state and posted transaction reference. |
| exchange_rates | User-specific effective-dated KHR-per-USD values. |
| notifications | Timestamped read/unread messages with unique per-owner deduplication keys. |
| audit_logs | Important ledger changes and resource identifiers. |
| idempotency_records | Unique per-owner request keys with fingerprints and successful resource IDs. |
| user_avatars | One copied Telegram profile photo per user (≤512 KB JPEG/PNG bytes, Telegram `file_unique_id`, fetch time); deleted on opt-out (`users.use_telegram_photo`) or when the Telegram photo is gone. V12. |
| receipt_deletions | Retryable private object removals after metadata or account deletion. The queue outlives the deleted account. |

Financial relationships use UUIDs and owner-qualified composite foreign keys. User deletion cascades through personal records. Archiving preserves financial history. Checks constrain transaction types, supported currencies, recurrence, positive amounts and valid periods. Indexes cover user/date, wallet, type, category, goal, occurrence and notification queries. The versioned SQL is the authoritative field/index inventory.

## Backup and recovery

Use the Supabase backup or point-in-time recovery features available on your project plan. Verify retention in the project settings. For independent backups, take encrypted logical dumps of the `finora` schema and separately back up the private receipt bucket. Protect dumps and keys as sensitive financial data. Restore into a separate database first, check Flyway history, validate constraints, reconcile wallet balances from entries, inspect allocations and verify object availability before switching application configuration. Database restores and object-store restores must refer to compatible points in time. Deletion from the live database does not remove historical backups before their retention period expires.

