# Finora 1.8: administration plan and inspection findings

## Findings before 1.8 (2026-11-30)

- **Authentication:** native username and password with Telegram verification (1.7). Sessions are HS256 JWT cookies backed by `auth_sessions`, checked on every request, with one device per user. Google sign-in and email are gone.
- **Roles:** none. Every signed-in account could use every personal API, and authorization was ownership only (`db.user()`).
- **Data access:** SQL through `common/Db`. Money is posted only through `Ledger` (and services that call it). Every financial write takes `db.lock(user)`.
- **Account status:** `users.status` existed and was always `ACTIVE`. Nothing suspended or soft-deleted accounts.
- **Audit:** `audit_logs` per user (ledger and auth events), with no administrator trail.
- **Telegram:** a durable inbox and outbox. `TelegramActor` runs bot work as the linked user, and notices go to the alert channel.
- **Not built in earlier releases, so not part of 1.8:** OCR and voice entry, the Mini App, and backup recovery codes (removed in 1.7).

## What changed

| Phase | Result |
| --- | --- |
| RBAC foundation | `V10__rbac_admin.sql`: roles, permissions, role_permissions, user_roles (one row per user, single-admin unique index), a default-role trigger, menus and role_menus |
| Dynamic navigation | `/auth/me` returns role, status, permissions, menus and default_route. The React shells render menus through a trusted icon and route registry. |
| Administrator sign-in | Password, then a Telegram code, then a session (`AdminLogin`). 15-minute idle and 8-hour absolute limits. Step-up for sensitive actions. |
| User management | `admin/AdminUsers`: list, filters, details, allow-listed edits, suspend and reactivate, logical delete and restore, reset request, sessions, activity |
| Financial intelligence | `admin/AdminFinance`: read-only transactions and SQL aggregates per currency, rankings and per-user summaries (audited) |
| Monitoring | `admin/AdminMonitoring`: audit logs, Telegram statistics and system health. `common/JobStatus` tracks background jobs. |
| Enforcement | URL rules, `@PreAuthorize` permissions, the `Db.lock` write guard, bot and actor role/status checks, and scheduler and notifier filters |

## Risks and how they are handled

- **Locking users out:** every existing account gets USER in the migration, and a trigger assigns USER on every insert.
- **An admin gaining financial power:** there is no wildcard and no financial-write permission for ADMIN. The URL rule sends `/api/**` to USER only, the `Db.lock` guard blocks writes, and there are no admin mutation services.
- **Stale privileges:** role and status are read in the same query that validates the session on every request.
- **Data loss on deletion:** deletion is logical only. Nothing is cascaded and nothing is erased.
- **Production rollout:** additive migration. Provisioning is off by default and needs explicit environment variables.
