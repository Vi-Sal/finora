# RBAC architecture (Finora 1.8)

There are two mutually exclusive roles. `user_roles` holds exactly one row per user (`user_id` is unique).

| Role | Authority | Who |
| --- | --- | --- |
| USER (id 1) | `ROLE_USER` | Every registration (assigned by the backend and by the `users_default_role` trigger) |
| ADMIN (id 2) | `ROLE_ADMIN` | Exactly one account. Enforced by the unique index `user_roles_single_admin` on `((true)) where role_id = 2`. |

## Tables

- **`roles`:** USER and ADMIN.
- **`permissions`:** codes with a module (PERSONAL, ADMIN, ACCOUNT).
- **`role_permissions`:** which role holds which permission.
- **`user_roles`:** the account's single role.
- **`menus`:** navigation, including `required_permission` and parent and child links.
- **`role_menus`:** which role sees which menu.
- **`admin_audit_logs`:** append-only.
- **`admin_password_resets`:** administrator-initiated reset requests.

## Permission matrix

| Permission | USER | ADMIN |
| --- | --- | --- |
| PERSONAL_DASHBOARD_VIEW, WALLET_*_OWN, TRANSACTION_*_OWN, BUDGET_*_OWN, SAVINGS_*_OWN, CATEGORY_MANAGE_OWN, RECURRING_MANAGE_OWN, PERSONAL_REPORT_VIEW and EXPORT, TELEGRAM_MANAGE_OWN | ✓ | — |
| PROFILE_MANAGE_OWN, SESSION_MANAGE_OWN | ✓ | — |
| ADMIN_DASHBOARD_VIEW, USER_LIST, USER_VIEW, USER_UPDATE, USER_STATUS_UPDATE, USER_SUSPEND, USER_ACTIVATE, USER_SOFT_DELETE, USER_RESTORE, USER_PASSWORD_RESET_REQUEST, USER_SESSION_REVOKE | — | ✓ |
| FINANCE_ANALYTICS_VIEW, FINANCE_USER_SUMMARY_VIEW, FINANCE_RANKINGS_VIEW, PLATFORM_ANALYTICS_VIEW (read-only) | — | ✓ |
| ADMIN_AUDIT_VIEW, TELEGRAM_STATISTICS_VIEW, SYSTEM_HEALTH_VIEW, ADMIN_PROFILE_MANAGE_OWN, ADMIN_SESSION_MANAGE_OWN | — | ✓ |

ADMIN holds no financial-write permission and no wildcard.

## Enforcement layers

1. **Every request:** `Tokens.authenticate` loads the role and active permissions in the same query that checks the session and that the account is ACTIVE. The authorities are `ROLE_<role>` plus each permission code. A missing role means no authorities, so access is denied.
2. **URL rules (`Security`):**
   - `/api/v1/admin/**` requires `ROLE_ADMIN`.
   - Auth, account, preferences and API docs are open to any signed-in role.
   - Every other `/api/**` route requires `ROLE_USER`. That covers all personal finance, Telegram settings and the live WebSocket.
3. **Method rules:** `@PreAuthorize("hasAuthority('…')")` on every admin endpoint. `@EnableMethodSecurity` is on.
4. **Service boundary:** `Db.lock()`, which every financial write calls first, refuses any principal whose role isn't USER (`Db.guardFinancialWrite`).
5. **Background and bot work:**
   - `TelegramActor` and `TelegramBot` require an ACTIVE USER account.
   - The recurring scheduler and Telegram summaries skip accounts that aren't ACTIVE USERs.
   - Suspended accounts' rules are kept, and missed runs are not replayed on reactivation.
6. **Account status:** an access token for a SUSPENDED or DELETED account fails at once. Sign-in reports suspension only to someone who knows the password.
