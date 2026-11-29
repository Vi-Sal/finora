# Administrator financial analytics (read-only)

`admin/AdminFinance` runs SQL aggregates inside `@Transactional(readOnly = true)`. PostgreSQL itself rejects writes in those transactions, which a test confirms. No financial service is injected, and responses are dedicated maps of aggregates, never entities.

## What's shown

- **Dashboard and Analytics overview:** per currency, the current recorded balances, then income, expenses, net, savings, transaction count, average and active users for the period.
- **Rankings:**
  - Metrics: highest recorded balance, income, expenses, savings or net cash flow, and most transactions.
  - Top 5, 10, 20 or 50, in one currency.
  - Labelled as recorded values, never "wealth".
- **Trends:**
  - income vs expenses, grouped by day, week or month
  - expenses by category name (aggregated across users, top 12)
  - currency distribution and feature adoption
  - registrations, active users and Telegram links per day

## Privacy

- **Aggregates first:** individual summaries contain only totals per currency, counts and a monthly trend. They never include transaction titles, notes, receipts or merchants.
- **Audit:** opening an individual summary writes `USER_FINANCIAL_SUMMARY_VIEWED`, and viewing rankings writes `FINANCIAL_RANKINGS_VIEWED`.
- **Caching:** platform aggregates are cached for at most `FINORA_ADMIN_ANALYTICS_CACHE_TTL_SECONDS` (60) and cleared on status changes. Per-user responses and authorization decisions are never cached.

See `FINANCIAL_METRIC_DEFINITIONS.md` for the formulas.
