# Authentication API (Finora 1.7)

Every `POST` needs the CSRF header. Fetch it from `GET /api/v1/auth/csrf`, which returns `{header, token}`. Errors are RFC 9457 problem JSON with a `detail` field. Rate-limited calls return `429`.

## Public

| Method and path | Body | Result |
| --- | --- | --- |
| `GET /api/v1/auth/options` | — | `{password:true, registration:true, telegram_bot}` |
| `POST /api/v1/auth/username/check` | `{username}` | `{available, problem?}` (60 per minute per IP) |
| `POST /api/v1/auth/register/init` | `{full_name, username}` | Status plus `deep_link`; sets the `FINORA_REG` cookie |
| `GET /api/v1/auth/register/status` | — (cookie) | `{kind, status, problem, full_name, username, telegram_username, awaiting_confirmation, phone_status, link_expires_at, expires_at, code_expires_at?, resend_in, bot_username}` |
| `POST /api/v1/auth/register/regenerate-link` | — | New `deep_link` (only while `TELEGRAM_PENDING`) |
| `POST /api/v1/auth/register/resend-otp` | — | New code; 429 during cooldown or once the hourly cap is reached |
| `POST /api/v1/auth/register/verify-otp` | `{code}` | `OTP_VERIFIED`; 422 incorrect (with attempts left), 410 expired, 429 too many attempts |
| `POST /api/v1/auth/register/complete` | `{password, confirm_password}` | `{status:"COMPLETED", username, recovery_codes[10]}`; sets the session cookies; 409 if retried |
| `POST /api/v1/auth/register/cancel` | — | `CANCELLED` |
| `POST /api/v1/auth/login` | `{username, password, remember}` | `{migration_required, must_change_password}`; 401 generic; 429 throttled or temporarily restricted |
| `POST /api/v1/auth/refresh`, `POST /api/v1/auth/logout` | — | Unchanged |
| `POST /api/v1/auth/forgot-password` | `{username}` | Generic `{message, resend_in}`; sets the `FINORA_RESET` cookie |
| `POST /api/v1/auth/reset-password/resend-otp` | `{username}` | Same as forgot-password |
| `POST /api/v1/auth/reset-password/verify` | `{username, code}` | `VERIFIED`; sets `FINORA_RESET_AUTH` (10 minutes, single use) |
| `POST /api/v1/auth/recovery-codes/redeem` | `{username, recovery_code}` | `VERIFIED`; sets `FINORA_RESET_AUTH` |
| `POST /api/v1/auth/reset-password/complete` | `{password, confirm_password}` | Password changed; every session revoked; no sign-in |

## Signed in

| Method and path | Body | Result |
| --- | --- | --- |
| `GET /api/v1/auth/me` | — | Profile, including `username`, `migration_required`, `has_phone`, `phone_masked`, `telegram_username`, `recovery_codes_left` (no email) |
| `POST /api/v1/account/change-password` (alias `/api/v1/auth/change-password`) | `{current_password, new_password, confirm_password}` | 204; other sessions revoked; Telegram notice |
| `GET /api/v1/account/recovery-codes` | — | `{remaining}` |
| `POST /api/v1/account/recovery-codes/generate` | `{password}` | `{recovery_codes[10]}`; earlier codes no longer work |
| `DELETE /api/v1/account/phone-number` | — | 204 |
| `GET /api/v1/auth/sessions`, `POST /api/v1/auth/sessions/revoke-all` | — | Unchanged (the spec's `/account/sessions` maps to these) |
| `DELETE /api/v1/users/me` | `{confirmation:"DELETE FINORA", password}` | Deletes the account |

## Migration (signed in with `migration_required`)

`POST /api/v1/auth/migration/init` with `{username, full_name?}`. Then `GET /api/v1/auth/migration/status` and `POST /api/v1/auth/migration/{regenerate-link,resend-otp,verify-otp,complete,cancel}`, with the same shapes as registration. The deep link starts with `mig_`.

## Telegram

All bot traffic still arrives through `POST /api/v1/integrations/telegram/webhook`, or long polling in local development. The bot handles:
- `/start reg_<token>` and `/start mig_<token>`
- the callback buttons `ra:y:<code>` and `ra:n:<code>`
- `contact` messages
- the reply-keyboard text "Skip for now"

These are handled before the financial bot sees an update. `POST /api/v1/integrations/telegram/link` and `DELETE …/link` now return 409. Telegram is connected during registration and can't be disconnected.
