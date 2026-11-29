# Finora Bot — setup

Bot: **@FinoraPeronalFinanceBot** (spelling as registered). Official references: [Bot API](https://core.telegram.org/bots/api), [bot features](https://core.telegram.org/bots/features).

## 1. BotFather

1. `/mybots` → FinoraPeronalFinanceBot → **API Token** → **Revoke current token** (the old token was pasted in a document and a chat). Put the new token only in `TELEGRAM_BOT_TOKEN` (local `.env`, Render secret).
2. **Edit Botpic**: upload `frontend/public/brand/icon-512.png` (the Glacier Blue Finora icon). The Bot API cannot set the profile photo.
3. Description, short description and the command menu are set by Finora at startup.

## 2. Local development (no public URL)

```env
TELEGRAM_ENABLED=true
TELEGRAM_BOT_TOKEN=<token>
TELEGRAM_WEBHOOK_SECRET=<16+ random characters>
TELEGRAM_MODE=polling
```

Start the backend. Polling runs only outside the `prod` profile and only when no webhook is registered, so a local run can never take over production. Prefer a separate test bot for development once production is live.

## 3. Link your account

Finora Web → **Settings → Telegram → Connect Telegram** → open the link or scan the QR code → **Start** in Telegram → back in Finora Web press **Approve connection** (within 5 minutes).

## 4. Production (Render)

See [TELEGRAM_DEPLOYMENT.md](TELEGRAM_DEPLOYMENT.md).

## 5. Admin alerts (optional)

Finora Bot can post an alert to an owner group or channel whenever an account is created
(password sign-up or first Google sign-in) and whenever anyone signs in. Each alert shows the
username, full name, email, method and the time in `TELEGRAM_ADMIN_TIMEZONE` (default
`Asia/Phnom_Penh`).

1. Add the bot to the group (for a channel, make it an administrator that can post).
2. Set `TELEGRAM_ADMIN_CHAT_ID` to the chat id (groups/channels start with `-100`).

Alerts are queued in the durable outbox and sent after the sign-up or sign-in commits, so a
Telegram outage never blocks signing in and a rolled-back registration never alerts. The bot
ignores every message posted in the admin chat. Code: `telegram/AdminAlerts.java`.

The same chat also receives service alerts (`telegram/ServiceAlerts.java`): **🟢 Finora started**
when the application is ready (environment, URL, Render commit and instance, startup time) and
**🔴 Finora stopping** at the start of a graceful shutdown (deploy, restart, Render spin-down) with
the uptime. A crash or forced kill cannot send a stop alert, so a start alert with no stop alert
before it means the previous run ended abruptly. Set `TELEGRAM_ADMIN_SERVICE_ALERTS=false` to turn
them off (recommended on a development machine).

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Settings shows “isn't configured” | `TELEGRAM_ENABLED`, token, webhook secret ≥ 16 characters |
| Bot silent locally | `TELEGRAM_MODE=polling`; a registered webhook blocks polling (`TELEGRAM_ADMIN_TASK=webhook-info`) |
| Bot silent on Render | webhook registered with the same secret; service awake; `getWebhookInfo` last error |
| “Telegram isn't allowed to do this” | Enable the permission in Settings → Telegram |
| Approval button missing | The link expired (5 min) — create a new one |
