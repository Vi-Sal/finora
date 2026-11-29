# User management

Only USER accounts are listed or manageable. The administrator never appears, and asking for the administrator's ID returns 404.

| Operation | Rules |
| --- | --- |
| List | Server pagination (20, 50 or 100; the backend caps at 100). Search by name or username. Filter by status, Telegram, registration date and last login. Sorting uses an allow-list. |
| Details | Overview, Telegram (IDs masked), Security (no secrets) and activity. Opening a profile writes `USER_PROFILE_VIEWED`. |
| Edit | Allow-listed fields only: full name, username, language and time zone. An optimistic `version` check returns 409 if the record changed. A username change needs a reason and step-up, and the user is told on Telegram. Role, password, Telegram identity, phone and money are never editable. |
| Suspend and reactivate | Reason and step-up required. Suspending ends every session and blocks sign-in, the bot and scheduled runs. Data is kept and the user is notified. |
| Delete | **Logical only.** Status becomes `DELETED` with `deleted_at` and `deleted_by`. Sessions end and access is disabled. Every financial row is kept. Requires a reason, typing the username and step-up. It's account deactivation, not data erasure. |
| Restore | Reason and step-up required. The account returns to ACTIVE with all of its data. The username and Telegram link were never released, so they can't have been reused. |
| Password reset request | The admin never sets or sees a password or code. The user gets a Telegram notice with a link to the normal Forgot password flow, and their current password keeps working until they finish. Status moves through REQUESTED, NOTIFICATION_SENT or DELIVERY_FAILED, then COMPLETED (when the user resets) or EXPIRED (after 24 hours). |
| Sessions | Lists start time, last activity, a device summary and status, using opaque references (an HMAC prefix), never raw IDs or tokens. One or all sessions can be revoked, with a reason and step-up. |
