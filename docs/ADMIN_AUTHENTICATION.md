# Administrator authentication

1. **Password:** `POST /auth/login` checks the password. For the ADMIN account it returns `{admin_otp_required: true}` and creates **no session**. A 6-digit code (purpose `ADMIN_LOGIN`) goes to the administrator's verified private Telegram chat. The challenge is tied to this browser by the HttpOnly cookie `FINORA_ADMIN_PRE`.
2. **Code:** `POST /auth/admin/verify {code}` creates the session. It's never "remembered", and it's marked `admin_verified_at` and `step_up_at`. A Telegram notice and a "sign-in" alert follow. `POST /auth/admin/resend` sends a new code, with the usual one-time-code limits.
3. **Limits:**
   - An admin session is valid only with `admin_verified_at` set and for at most 8 hours (`FINORA_ADMIN_SESSION_MAX_HOURS`).
   - Refreshing fails after 15 idle minutes (`FINORA_ADMIN_SESSION_IDLE_MINUTES`).
   - One device per account, as for every user.
4. **Step-up:** suspend, delete, restore, reset request, ending sessions and username changes require a Telegram code verified within `FINORA_ADMIN_STEP_UP_TTL_SECONDS` (default 300). Otherwise the API answers 403 with `code: STEP_UP_REQUIRED`, and the console prompts for a code (`POST /admin/step-up/send` and `/admin/step-up/verify`). Signing in counts as a fresh verification.
5. **Audit:** `ADMIN_LOGIN_SUCCESS`, `ADMIN_LOGIN_FAILED` and `ADMIN_OTP_VERIFIED` are recorded. Permission denials are recorded as `ADMIN_PERMISSION_DENIED`.

Normal users keep plain username and password sign-in.
