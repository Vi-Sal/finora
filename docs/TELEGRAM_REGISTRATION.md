# Telegram registration and phone sharing

## What the user sees in Telegram

1. **Start:** `/start reg_…` (from **Open Telegram** or the QR code) shows **🔐 Connect Telegram to Finora**, with their name and username and the buttons **✅ Yes, connect** and **✖️ Cancel**.
2. **Problems are explained in the chat and on the web page:**
   - **This Telegram account already belongs to Finora:** sign in, or use Forgot password.
   - **Link expired or already used:** create a new link on the web page.
3. **After Yes:**
   - The user is told Telegram is connected.
   - If `FINORA_TELEGRAM_PHONE_COLLECTION_ENABLED=true`, a reply keyboard offers **📱 Share my phone number** (Telegram's `request_contact`) and **Skip for now**.
   - The **🔐 Finora Account Verification** message with the six-digit code is sent immediately. It has a **📋 Copy code** button (`copy_text`), and `protect_content` is set.
4. **Phone:**
   - Sharing their own contact stores the number in E.164 format.
   - Someone else's contact is refused.
   - Skipping, or ignoring the request, never blocks registration.
   - The keyboard is removed after sharing or skipping.
5. **After the password is created:** **🎉 Welcome to Finora** arrives, and the account can use every bot feature straight away.

Messages exist in English and Khmer (`messages_*.properties`, keys `auth.*`). Telegram's `language_code` chooses the language.

## After registration

- Every message from a linked user refreshes the stored Telegram username, first and last name and language in `telegram_accounts`. These are display only; the identity stays the numeric Telegram user ID. Each change is written to `audit_logs` as `TELEGRAM_PROFILE_UPDATED`, with the before and after values.
- `/phone` offers the share-contact button at any time. Only the user's own number is saved, to `users.phone_number` with source `TELEGRAM_CONTACT`. Telegram never gives a bot a phone number unless the user taps share.
- Account upgrades (migration) also offer the phone button.
- The Finora username is shown without `@`; `@` is used only for Telegram usernames.

## Testing with a separate bot

Never test against the production bot or its webhook.

1. Create a test bot with BotFather.
2. Put its token in a local `.env`, with `TELEGRAM_MODE=polling` and `TELEGRAM_BOT_USERNAME=<test bot>`.
3. Make sure that bot has no webhook. Polling refuses to start while one is set.

Automated tests never contact Telegram:
- **`TelegramIT`** mocks `TelegramApi` and drives the real webhook.
- **The browser fixture** (`./gradlew browserFixture`) captures Bot API calls. It also exposes `/__fixture/telegram/connect?link=…&username=…` and `/__fixture/telegram/code`, so Playwright can register end to end.
