# Administration security review (Finora 1.8)

| Threat | Mitigation |
| --- | --- |
| Broken access control / vertical escalation | URL rules (`/admin/**` ADMIN only; other `/api/**` USER only), `@PreAuthorize` on each admin endpoint, and authorities loaded from the database on every request |
| Horizontal escalation / IDOR | Personal APIs stay scoped to `db.user()`. Admin targets are limited to USER accounts (`AdminSupport.target`). |
| Financial changes by the administrator | No ADMIN financial-write permission. `/api/**` personal routes are USER only. The `Db.lock` service guard blocks writes. Analytics run in read-only transactions with no write services. Bot and actor refuse non-USER accounts. Tests cover direct HTTP, service calls and Telegram. |
| Impersonation / setting passwords | No such endpoints. Resets go only through the user's own Telegram code flow. Sessions are never created for another user. |
| Mass assignment / role manipulation | Allow-listed request records. Role and permissions are never read from requests. The default role is set by the backend and a trigger. The single-admin unique index prevents a second ADMIN. |
| Session fixation, replay, CSRF | New session per sign-in (one device). Refresh rotation and reuse detection. CSRF on every write. Admin sessions are short, never remembered, and need the code. |
| Code replay | One-time codes are single-use, purpose-bound and HMAC-stored, with attempt and send limits. Step-up codes are separate. |
| Sensitive data exposure | Masked phone numbers and Telegram IDs. Opaque session references. Sanitized health and Telegram data. No secrets in `/me` or any admin response. |
| Insecure caching | Only platform aggregates are cached, and only briefly. The service worker caches static files only, never API responses. |
| Race conditions | Optimistic `version` on edits, a database single-admin index, and row locks in the provisioning and one-time-code services |
| Cascading deletion | Admin deletion is logical. No repository delete is called. Every foreign key cascade stays unused. |
| Telegram identity reassignment | Not possible from the console. Unlinking is blocked. Identity is the numeric Telegram ID. |

## Remaining limitations

- **One device per account:** the admin can't keep the console open on two devices at once.
- **Breached-password check fails open:** if HIBP is unreachable, the local list of common passwords is still applied.
- **Restricted database role:** the application uses one database role. A separate read-only PostgreSQL role for analytics isn't set up; read-only transactions and service separation are the boundary.
- **Single instance:** analytics cache and job status are in memory.
