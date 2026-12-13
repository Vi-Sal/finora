# REST API

The API prefix is `/api/v1`. All private routes derive ownership from the authenticated Google-backed session. After sign-in, open [Swagger UI on localhost](http://localhost:8080/swagger-ui/index.html) or [the OpenAPI contract](http://localhost:8080/v3/api-docs). The production app uses the same paths on its own origin.

| Resource | Routes |
| --- | --- |
| Session | GET `/auth/me`, GET `/auth/csrf`, GET `/auth/options`, POST `/auth/register` `{full_name,username,email}`, POST `/auth/login` `{identifier,password,remember}`, POST `/auth/refresh` (rotates tokens; 401 `code` MISSING, EXPIRED, SIGNED_IN_ELSEWHERE or REUSED), GET `/auth/sessions`, POST `/auth/sessions/revoke-all`, POST `/auth/change-password` `{current_password,new_password}`, POST `/auth/password-reset` `{email}`, POST `/auth/logout`. A session that signed in with a one-time password receives 403 `{code:"PASSWORD_CHANGE_REQUIRED"}` on every non-auth API until it changes its password. Optional Google initiation and callback are `/oauth2/authorization/google` and `/login/oauth2/code/google` outside the API prefix. |
| Profile | GET/PATCH/DELETE `/users/me`, GET `/users/me/export`, GET/PATCH `/preferences`, POST `/onboarding`. |
| Dashboard | GET `/dashboard/summary`, `/dashboard/cash-flow`, `/dashboard/spending-breakdown`, `/dashboard/balance-trend`, `/dashboard/insights`, `/dashboard/wallet-allocation`. |
| Transactions | GET/POST `/transactions`, GET/PUT/DELETE `/transactions/{id}`, POST `/transactions/{id}/duplicate`, GET `/transactions/export`. DELETE reverses. PUT returns the replacement UUID. |
| Wallets | GET/POST `/wallets`, GET/PUT `/wallets/{id}`, POST `/wallets/{id}/archive`, `/wallets/{id}/adjustments`, `/wallets/{id}/reconcile`, `/wallets/transfers`, GET `/wallets/{id}/transactions`. |
| Categories and rates | GET/POST `/categories`, PUT/DELETE `/categories/{id}`, GET/POST `/exchange-rates`, DELETE `/exchange-rates/{id}`. |
| Saving goals | GET/POST `/saving-goals`, GET/PUT `/saving-goals/{id}`, POST `/saving-goals/{id}/contributions`, `/saving-goals/{id}/withdrawals`, `/saving-goals/{id}/fund-with-transfer`, `/saving-goals/simulate`, GET `/saving-goals/{id}/history`. |
| Budgets | GET/POST `/budgets`, GET/PUT/DELETE `/budgets/{id}`, GET `/budgets/summary`, POST `/budgets/{id}/duplicate`. |
| Recurring | GET/POST `/recurring-transactions`, PUT `/recurring-transactions/{id}`, POST `/{id}/pause` and `/{id}/resume` under that collection, GET `/recurring-transactions/upcoming` and `/recurring-transactions/{id}/history`, POST `/recurring-occurrences/{id}/confirm` and `/recurring-occurrences/{id}/skip`. |
| Calendar | GET `/calendar`, `/calendar/daily-summary`. |
| Analytics | GET `/analytics/overview`, `/analytics/income`, `/analytics/expenses`, `/analytics/categories`, `/analytics/savings`, `/analytics/trends`, `/analytics/patterns` and `/analytics/export`. |
| Notifications | GET `/notifications`, PATCH `/notifications/{id}/read`, POST `/notifications/read-all`. |
| Telegram | GET `/integrations/telegram/status`, POST `/integrations/telegram/link`, POST `/link/approve`, `/link/reject`, DELETE `/link`, GET/PATCH `/preferences`, GET/PATCH `/permissions`, GET `/activity`, POST `/test-notification` (all under `/integrations/telegram`, signed-in session). Webhook POST `/integrations/telegram/webhook` (secret header). Internal POST `/internal/telegram/notifications/process-due` (scheduler secret). Transaction lists accept `source`. |
| Receipts | GET `/receipts/config`, GET/POST `/transactions/{id}/receipts` (multipart field `file`), GET `/receipts/{id}` for an authorized download. |

## Ping

`GET /api/v1/ping` — public, no database, `Cache-Control: no-store` → `{"status":"ok","time":"2026-11-29T11:00:00Z"}`. Called every minute by the app itself on Render to stay awake (see `deployment.md`).

## Live updates (WebSocket)

`GET /api/v1/live` upgrades to a WebSocket. It is authenticated by the `FINORA_ACCESS` cookie
during the handshake (401 otherwise; 403 while a password change is pending) and accepts only
same-origin pages (plus `FRONTEND_URL` when set). The server sends:

- `{"type":"ready"}` once connected;
- `{"type":"changed","action":"TRANSACTION_POSTED","source":"TELEGRAM"}` after any change to the
  user's data commits (`source` is `WEB`, `TELEGRAM` or `RECURRING`; `action` is the audit action
  or `WEB_UPDATE`). No amounts or records are sent: clients refetch through the REST API.

Sockets of a revoked or expired session are closed with code `4401` within 30 seconds; the web
client then refreshes its session (or shows sign-in) and reconnects with back-off. Clients may
send `ping`; anything sent is ignored. Code: `live/LiveUpdates.java`, `live/WebChanges.java`,
`frontend/src/services/live.ts`.

## Profile photo

`GET /api/v1/account/avatar` returns the signed-in account's Telegram profile photo (JPEG or PNG, `Cache-Control: private, max-age=86400`) or 404. Add `?v=<avatar_version>` from `/auth/me` so a new photo bypasses the cache. `PATCH /api/v1/account/avatar-preference` with `{"use_telegram_photo": false}` deletes the stored copy and stops fetching; `true` fetches it again in the background (pages update through the live channel).

## Requests and responses

Use JSON with snake_case field names, UUID identifiers, decimal strings and ISO local dates. `X-Request-ID` identifies a request. Authentication is carried only by HttpOnly cookies (`FINORA_ACCESS` JWT, `FINORA_REFRESH` JWT); tokens never appear in response bodies. On a 401 call POST `/auth/refresh` once and retry. Fetch `/auth/csrf` and send the returned token in its specified header on state-changing requests, including logout and refresh. Send a fresh UUID in `Idempotency-Key` for transaction creation, transfers, edits, duplicates and saving allocations. Preserve the same key and exact request body when retrying that operation.

Transaction list filters include `from`, `to`, `wallet`, `category`, `min`, `max`, `currency`, `type`, `status` and `search`. Search matches title, notes, category and tags literally (wildcards are escaped). Sort values are `newest`, `oldest` and `amount`. Each item includes `direction` (1 credit, −1 debit) for the primary wallet. A list returns `{items,total,page,size}` with zero-based pages and a maximum page size of 100. CSV export honors the same filters and quotes cells. Reports accept inclusive dates, optional wallet and output currency. Cash-flow reports support `group=day`. Insights return `{tone,title,body,path}` where tone is `positive`, `warning` or `info`. `POST /onboarding` accepts an optional base `currency` separate from the first wallet's currency. Monetary nulls mean unavailable conversion or calculation. Report dates and originating currency remain explicit.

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

For a transfer, omit the category, set `destination_wallet_id` and, for different currencies, provide the agreed destination units per source unit in `agreed_rate`. A fee is denominated in the source currency. For a refund, use type `REFUND`, supply the original `parent_id` and use its wallet. For a signed correction use `{delta,reason}` on the wallet adjustments endpoint. To reconcile, send the counted balance as `{actual_balance,note}` to `/wallets/{id}/reconcile`; the server posts only the difference and returns `{delta,id,wallet}`.

A missing session yields 401 on private reads, failed CSRF/access checks yield 403, unknown or unowned resources generally yield 404, conflicts yield 409 and invalid financial operations yield 422. Business/field validation returns RFC 9457 Problem Details with human-readable `detail` and optional `fields`. Security filters may return an empty response body. Schema and error examples in Swagger complement the SQL projection inventory.

