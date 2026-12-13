# Administrator API (`/api/v1/admin`, ADMIN only)

Every endpoint needs an administrator session plus the listed permission. Write calls also need CSRF. Paged responses look like `{content, page, size, total_elements, total_pages}`. Cached aggregates look like `{data, last_updated}`.

| Method and path | Permission | Notes |
| --- | --- | --- |
| GET `/dashboard`, `/dashboard/user-growth`, `/dashboard/financial-trends`, `/dashboard/recent-activity` | ADMIN_DASHBOARD_VIEW | `from`, `to`, `currency`, `status`, `group` |
| GET `/users`, `/users/statistics` | USER_LIST | `q`, `status`, `telegram`, `registered_from` and `_to`, `login_from` and `_to`, `sort`, `dir`, `page`, `size` |
| GET `/users/{id}`, `/users/{id}/activity`, `/users/{id}/sessions` | USER_VIEW | |
| GET `/users/{id}/avatar` | USER_VIEW | Telegram profile photo bytes (JPEG/PNG, private cache, `?v=avatar_version`); 404 when none or not a USER. Not audited per image. |
| PATCH `/users/{id}` | USER_UPDATE | `{full_name, username, language, timezone, reason, version}` |
| PATCH `/users/{id}/status` | USER_STATUS_UPDATE plus USER_SUSPEND or USER_ACTIVATE | `{status: SUSPENDED or ACTIVE, reason}`, step-up |
| DELETE `/users/{id}` | USER_SOFT_DELETE | `{reason, confirm_username}`, step-up, logical |
| POST `/users/{id}/restore` | USER_RESTORE | `{reason}`, step-up |
| POST `/users/{id}/reset-password` | USER_PASSWORD_RESET_REQUEST | `{reason}`, step-up. The response has a status only. |
| GET `/users/{id}/password-reset-status` | USER_PASSWORD_RESET_REQUEST | |
| POST `/users/{id}/revoke-sessions`, `/users/{id}/sessions/{ref}/revoke` | USER_SESSION_REVOKE | `{reason}`, step-up |
| GET `/users/{id}/financial-summary`, `/users/{id}/financial-trends` | FINANCE_USER_SUMMARY_VIEW | Read-only and audited |
| GET `/analytics/overview`, `/analytics/income-expenses`, `/analytics/currencies`, `/analytics/categories` | FINANCE_ANALYTICS_VIEW | |
| GET `/analytics/rankings` | FINANCE_RANKINGS_VIEW | `metric` = balance, income, expenses, savings, net or transactions; `currency`; `limit` up to 50; audited |
| GET `/analytics/user-growth`, `/analytics/feature-adoption` | PLATFORM_ANALYTICS_VIEW | |
| GET `/audit-logs`, `/audit-logs/{id}` | ADMIN_AUDIT_VIEW | `q`, `action`, `result`, `target`, `from`, `to` |
| GET `/telegram/statistics`, `/telegram/health`, `/telegram/delivery-history` | TELEGRAM_STATISTICS_VIEW | Metadata only |
| GET `/system/health`, `/system/information`, `/system/jobs` | SYSTEM_HEALTH_VIEW | Sanitized |
| PATCH `/profile` | ADMIN_PROFILE_MANAGE_OWN | `{full_name}` |
| POST `/step-up/send`, `/step-up/verify` | (administrator) | |

Public auth endpoints: `POST /api/v1/auth/admin/verify` and `POST /api/v1/auth/admin/resend`.

There are no admin endpoints for financial changes, role assignment, impersonation or setting passwords.
