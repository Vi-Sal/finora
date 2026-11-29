# Finora Bot — security

- Token, webhook secret and scheduler secret are environment variables only. Telegram URLs contain the token, so the client never logs URLs or exception messages; error text is sanitised.
- Webhook: `X-Telegram-Bot-Api-Secret-Token` compared in constant time; 401 when missing/wrong; 1 MB body limit; JSON validated; only the exact webhook and scheduler paths bypass CSRF.
- Identity = Telegram numeric user id (BIGINT), never usernames or display names. Links are bound to the private chat they were made in; group/channel chats are refused.
- Linking: 192-bit random token, only its SHA-256 stored, 5-minute lifetime, single use, requires approval from the signed-in web session within 5 minutes; one live link per Telegram account and per Finora account (unique indexes); no silent replacement.
- Unlinking (web or /unlink) cancels drafts, conversations and queued messages immediately.
- Permissions are checked on the server at draft time **and again at confirmation**; high-risk mutations default off; unavailable features cannot be enabled.
- callback_data contains only short random codes or list indices — no amounts, user ids or JSON.
- Per-user rate limit (40 updates/minute). Unlinked users only see the welcome screen.
- Privacy mode masks balances and totals; scheduled messages use `protect_content`. Telegram bot chats are not end-to-end encrypted and delivered messages remain in chat history — the bot says so when linking and in /privacy.
- Exports and account administration stay behind Finora Web sign-in. The bot never asks for bank credentials, PINs, OTPs or card data.
