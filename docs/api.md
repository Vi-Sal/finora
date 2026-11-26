# REST API

The API prefix is `/api/v1`. All private routes derive ownership from the authenticated Google-backed session. After sign-in, open [Swagger UI on localhost](http://localhost:8080/swagger-ui/index.html) or [the OpenAPI contract](http://localhost:8080/v3/api-docs). The production app uses the same paths on its own origin.

| Resource | Routes |
| --- | --- |
| Session | GET `/auth/me`, GET `/auth/csrf`, POST `/auth/logout`. Google initiation and callback are `/oauth2/authorization/google` and `/login/oauth2/code/google` outside the API prefix. |
| Profile | GET/PATCH/DELETE `/users/me`, GET `/users/me/export`, GET/PATCH `/preferences`, POST `/onboarding`. |
| Dashboard | GET `/dashboard/summary`, `/dashboard/cash-flow`, `/dashboard/spending-breakdown`, `/dashboard/balance-trend`, `/dashboard/insights`, `/dashboard/wallet-allocation`. |
| Transactions | GET/POST `/transactions`, GET/PUT/DELETE `/transactions/{id}`, POST `/transactions/{id}/duplicate`, GET `/transactions/export`. DELETE reverses. PUT returns the replacement UUID. |
| Wallets | GET/POST `/wallets`, GET/PUT `/wallets/{id}`, POST `/wallets/{id}/archive`, `/wallets/{id}/adjustments`, `/wallets/transfers`, GET `/wallets/{id}/transactions`. |
| Categories and rates | GET/POST `/categories`, PUT/DELETE `/categories/{id}`, GET/POST `/exchange-rates`. |
| Saving goals | GET/POST `/saving-goals`, GET/PUT `/saving-goals/{id}`, POST `/saving-goals/{id}/contributions`, `/saving-goals/{id}/withdrawals`, `/saving-goals/{id}/fund-with-transfer`, `/saving-goals/simulate`, GET `/saving-goals/{id}/history`. |
| Budgets | GET/POST `/budgets`, GET/PUT/DELETE `/budgets/{id}`, GET `/budgets/summary`, POST `/budgets/{id}/duplicate`. |
| Recurring | GET/POST `/recurring-transactions`, PUT `/recurring-transactions/{id}`, POST `/{id}/pause` and `/{id}/resume` under that collection, GET `/recurring-transactions/upcoming` and `/recurring-transactions/{id}/history`, POST `/recurring-occurrences/{id}/confirm` and `/recurring-occurrences/{id}/skip`. |
| Calendar | GET `/calendar`, `/calendar/daily-summary`. |
| Analytics | GET `/analytics/overview`, `/analytics/income`, `/analytics/expenses`, `/analytics/categories`, `/analytics/savings`, `/analytics/trends`, `/analytics/patterns` and `/analytics/export`. |
| Notifications | GET `/notifications`, PATCH `/notifications/{id}/read`, POST `/notifications/read-all`. |
| Receipts | GET `/receipts/config`, GET/POST `/transactions/{id}/receipts` (multipart field `file`), GET `/receipts/{id}` for an authorized download. |

## Requests and responses

Use JSON with snake_case field names, UUID identifiers, decimal strings and ISO local dates. `X-Request-ID` identifies a request. Fetch `/auth/csrf` and send the returned token in its specified header on state-changing requests, including logout. Refresh the token after a new session. Send a fresh UUID in `Idempotency-Key` for transaction creation, transfers, edits, duplicates and saving allocations. Preserve the same key and exact request body when retrying that operation.

Transaction list filters include `from`, `to`, `wallet`, `category`, `min`, `max`, `currency`, `type`, `status` and `search`. Sort values are `newest`, `oldest` and `amount`. A list returns `{items,total,page,size}` with zero-based pages and a maximum page size of 100. CSV export honors the same filters and quotes cells. Reports accept inclusive dates, optional wallet and output currency. Cash-flow reports support `group=day`. Monetary nulls mean unavailable conversion or calculation. Report dates and originating currency remain explicit.

An expense request body looks like this:

```json
{
  "type": "EXPENSE",
  "title": "Groceries",
  "amount": "12.50",
  "wallet_id": "<owner wallet UUID>",
  "category_id": "<owner expense category UUID>",
  "transaction_date": "2026-11-25",
  "tags": ["household"]
}
```

For a transfer, omit the category, set `destination_wallet_id` and, for different currencies, provide the agreed destination units per source unit in `agreed_rate`. A fee is denominated in the source currency. For a refund, use type `REFUND`, supply the original `parent_id` and use its wallet. For a reconciliation delta use `{delta,reason}` on the wallet adjustments endpoint.

A missing session yields 401 on private reads, failed CSRF/access checks yield 403, unknown or unowned resources generally yield 404, conflicts yield 409 and invalid financial operations yield 422. Business/field validation returns RFC 9457 Problem Details with human-readable `detail` and optional `fields`. Security filters may return an empty response body. Schema and error examples in Swagger complement the SQL projection inventory.

