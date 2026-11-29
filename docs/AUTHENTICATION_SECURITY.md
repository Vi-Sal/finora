# Authentication security (Finora 1.7)

## Secrets at rest

- **Passwords:** Argon2id (19 MiB memory, 2 iterations, 1 lane, 16-byte salt). Legacy BCrypt hashes still verify and are upgraded on the next successful sign-in, or during migration. Hashing is bounded by a semaphore (`AUTH_HASH_CONCURRENCY`, default 4), so a burst of sign-ins can't exhaust the 512 MB instance.
- **One-time codes, deep-link tokens, browser bindings, and reset authorisations:** stored only as HMAC-SHA256 keyed with `AUTH_OTP_HMAC_SECRET`. Each kind uses its own domain separator, and digests are compared in constant time. Production refuses to start without the key.
- **Codes never touch the database or the outbox.** The bot sends them directly and synchronously to the verified private chat. They're never logged, never posted to the alert channel, and never returned by an API.

## One-time codes

Codes have these properties:
- **Format:** six digits from `SecureRandom`.
- **Lifetime:** valid for 5 minutes.
- **Resending:** a 60-second cooldown between sends, and at most 5 sends an hour per subject. Resending can't reset either limit.
- **Validity:** sending a new code invalidates the previous one, each code is single-use, and it's tied to its purpose (`REGISTRATION`, `PASSWORD_RESET`, `ACCOUNT_MIGRATION`), so a code for one purpose is rejected for another.
- **Attempts:** at most 5 per code. Attempts are counted in a separate transaction with the row locked, so failed or concurrent attempts always count.

## Abuse controls

- **Rate limits:** PostgreSQL fixed windows (`auth_rate_limits`) per IP, per username, per registration and globally, for every auth endpoint. The in-memory `LoginThrottle` also still applies.
- **Failed sign-ins:**
  - Every failure gets the same message.
  - Delays grow with repeated failures (up to 2 seconds).
  - After 5 failures the account is restricted for 15 minutes. It's never locked permanently.
  - An unknown username costs the same time as a real one.
- **No enumeration:** forgot-password, resend and recovery requests answer identically whether or not an account exists.

## Telegram identity

- **Source of identity:** it comes only from the verified bot update, meaning the numeric user ID and the private chat ID. The browser never submits Telegram data.
- **Who can act:** group chats and channels are refused. The admin channel is ignored. Only the Telegram account that opened the link, in its own chat, can press Confirm.
- **Durable webhook processing:** the inbox's idempotency means a retried webhook can't double-process anything.
- **Usernames:** the Finora username is the user's free choice and is independent of Telegram. The Telegram username is optional, stored for display only, and never used as an identity key. Changing it later doesn't change the Finora login.
- **Phone numbers:**
  - Only the sender's own contact is accepted (`contact.user_id == from.id`).
  - Numbers are normalised to E.164 with libphonenumber, with KH as the default region.
  - They're marked `TELEGRAM_CONTACT` and are never claimed as SMS-verified.
  - They're masked in the UI, removable by the user, and never used for sign-in or matching.
  - The raw update is cleared from the inbox after processing.
- **Unlinking:** Telegram can't be unlinked, because it's the recovery channel.

## Sessions and browser binding

- **Cookies:** the registration, reset and reset-authorisation cookies are HttpOnly and SameSite=Strict, limited to path `/api/v1/auth`, and Secure in production. The server stores only their HMAC.
- **New sessions:** registration, migration and every sign-in create a new session (a new `sid`). A password reset revokes every session.
- **Stored state:** sessions are PostgreSQL-backed JWTs (see `AUTHENTICATION_ARCHITECTURE.md`). Nothing sensitive lives in `localStorage`.

## Alert channel (`TELEGRAM_ADMIN_CHAT_ID`)

The alert channel receives only:
- service start and stop
- "new account" and "sign-in" notices with the username and name

It never receives codes, passwords, hashes, tokens, session IDs, phone numbers or financial data. Email was removed from alerts.

## Known limitations

- **Re-linking Telegram (`TELEGRAM_RELINK`) is disabled.** A user can't swap to a different Telegram account yet. The purpose exists in the schema, but the flow isn't built, because it needs the current password plus verification of both the old and new identities.
- **Telegram is the only recovery channel.** Backup recovery codes were removed (owner decision) to keep sign-in simple. A user who loses access to their Telegram account can't reset their password, and there's deliberately no manual bypass.
- **Breached-password check fails open.** It uses the Have I Been Pwned range API (k-anonymity, padded responses). If the service is unreachable, sign-up continues with the local common-password list only.
