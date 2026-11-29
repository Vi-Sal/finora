# Authentication architecture (Finora 1.7)

Finora signs users in with a **native username and password**. **Telegram** (Finora Bot, `@FinoraPeronalFinanceBot`) is the identity and recovery channel. It verifies ownership at sign-up, delivers one-time codes, and receives security notices. Google sign-in and email delivery have been removed.

## Building blocks

| Concern | Code | Storage |
| --- | --- | --- |
| Registration and migration state machine | `security/Registration.java` | `auth_registrations` |
| Telegram side (deep links, confirm, phone, code delivery, notices) | `telegram/TelegramIdentity.java`, routed first in `TelegramBot.handle` | — |
| One-time codes | `security/Otp.java` | `auth_otp_challenges` (HMAC only) |
| Passwords (policy, Argon2id, legacy BCrypt) | `security/Passwords.java` | `users.password_hash` |
| Usernames and full names | `security/Usernames.java` | `users.username`, `users.normalized_username` |
| Sign-in, password change, recovery codes, phone removal | `security/PasswordAuth.java` | `users`, `auth_recovery_codes` |
| Forgot password and recovery-code redemption | `security/Recovery.java` | `auth_otp_challenges` (reset authorisation) |
| Rate limits and cleanup | `security/RateLimits.java` | `auth_rate_limits` |
| Browser-binding cookies | `security/AuthCookies.java` | — |
| Keys, TTLs, HMAC | `security/AuthPolicy.java` | env `AUTH_*` |
| Sessions (unchanged model) | `security/Tokens.java`, `JwtCookieFilter.java`, `SessionApi.java` | `auth_sessions` |

## Flows

**Registration.** The user enters full name and username, which must equal their Telegram username. The server creates a request bound to this browser by the HttpOnly cookie `FINORA_REG`. The browser receives a deep link `t.me/FinoraPeronalFinanceBot?start=reg_<43-char token>`.

The user presses Start in Telegram. The bot checks:
- the chat is private
- the token is valid, unexpired and unused
- the Telegram username matches
- the Telegram user ID isn't already linked to another Finora account

The bot asks for explicit confirmation. On "Yes, connect":
- The status becomes `TELEGRAM_CONNECTED`.
- An optional "share phone number" keyboard is shown.
- A six-digit code is sent to the private chat, and the status becomes `OTP_PENDING`.

The browser polls for status, the user enters the code, and the status becomes `OTP_VERIFIED`. The user then creates a password, and in a single transaction the server:
- creates the user and seeds default data
- links Telegram
- issues 10 recovery codes
- signs the browser in

The status becomes `COMPLETED`, and the bot sends a welcome message.

**Sign-in.** Username and password at `POST /api/v1/auth/login`. No code is needed for normal sign-ins. A notice goes to the user's own Telegram chat.

**Forgot password.** The user enters a username. The response is the same whether or not the account exists. If it exists and has Telegram linked, a code goes to its chat. A verified code issues a short-lived, single-use reset authorisation (the HttpOnly cookie `FINORA_RESET_AUTH`). The user sets a new password, every session is revoked, and the user is sent to the sign-in page. A backup recovery code can replace the Telegram code.

**Migration.** An existing account has `auth_migration_required`. It signs in with its old password, which proves ownership. `PasswordChangeGate` then blocks everything except `/api/v1/auth/**`. The same state machine runs with `kind=MIGRATION` (`mig_` links, code purpose `ACCOUNT_MIGRATION`). Completion updates the same user row, so the user ID and all data are preserved. See `AUTHENTICATION_MIGRATION.md`.

## Registration states

```
TELEGRAM_PENDING ──/start reg_ + checks──▶ (awaiting confirmation) ──Yes──▶ TELEGRAM_CONNECTED
   │  (problem: USERNAME_MISMATCH | TELEGRAM_USERNAME_MISSING | TELEGRAM_ALREADY_REGISTERED)
TELEGRAM_CONNECTED ──code sent──▶ OTP_PENDING ──code verified──▶ OTP_VERIFIED ──password──▶ COMPLETED
any open state ──timeout──▶ EXPIRED      any open state ──Cancel (web or bot)──▶ CANCELLED
```

`PROFILE_CREATED` and `PASSWORD_PENDING` exist in the schema for completeness. `init` moves directly to `TELEGRAM_PENDING`, and `OTP_VERIFIED` is the password-pending state. The phone number is separate metadata (`phone_status`) and never blocks a transition. The backend enforces every transition, so calling an endpoint out of order returns 409.

## Sessions

The session model is unchanged:
- **Cookies:** stateless HS256 JWT cookies. `FINORA_ACCESS` lasts 15 minutes. `FINORA_REFRESH` lasts 30 days with "keep me signed in", otherwise a browser session plus 12 hours.
- **Revocation:** both cookies are tied to a row in `auth_sessions`, which is checked on every request, so revocation takes effect immediately.
- **Rotation:** refresh tokens rotate on every use, and reuse is detected.
- **One device:** each user has one active device, and every sign-in starts a new session ID.
- **Persistence:** sessions survive a Render restart because they live in PostgreSQL.
- **CSRF:** protected with an HttpOnly cookie token.
