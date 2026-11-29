# Finora Bot — commands

Generated from `TelegramBot.COMMANDS` (also registered with `setMyCommands` in English and Khmer). Commands marked † need a permission that is **off by default** (enable in Settings → Telegram).

| Command | Purpose | Permission |
| --- | --- | --- |
| /start, /menu, /dashboard | Welcome, main menu with this month's overview | View summaries |
| /help | Commands and examples | — |
| /expense, /income | Record (with arguments, e.g. `/expense 3.50 lunch`, or guided) | Record transactions |
| /transfer † | `Transfer $100 ABA to ACLEDA` (cross-currency: `rate 4100`, optional `fee 1`) | Transfers |
| /transactions, /today, /yesterday, /search | History with pagination | View history |
| /edit | Opens the chosen transaction in Finora Web | View history |
| /delete † | Permanently delete a chosen transaction (audited) | Delete transactions |
| /undo | Delete your last Telegram entry from the last 24 h | Record transactions |
| /wallets, /balance | Balances and reservations | View balances |
| /defaultwallet, /categories | Default expense wallet; category list | Record transactions |
| /goals | Saving goals with progress bars | View goals |
| /save †, /withdraw † | `Save $50 for Emergency Fund` | Manage savings |
| /budgets, /remaining | Active budgets, remaining, daily allowance | View budgets |
| /safetospend | Safe-to-spend planning estimate | View summaries |
| /summary, /monthly, /report | Monthly report with previous/next | View summaries |
| /weekly, /yearly, /cashflow, /spending, /insights | Reports | View summaries |
| /calendar, /bills, /subscriptions, /recurring | Upcoming items; Mark as paid / Skip † | View summaries |
| /notifications | Recent Finora alerts | Receive notifications |
| /export, /web | Links to Finora Web (exports stay behind web sign-in) | — |
| /settings, /privacy, /language, /currency, /account | Preferences | — |
| /link, /unlink, /cancel | Connection and cancel | — |

## Natural language (no command needed)

English: `Lunch $3.50` · `Coffee 6000 KHR` · `Dinner 5$` · `Fuel $10 ABA` · `Food $4 yesterday` · `+650 Salary` · `Received $200 freelance` · `Bonus 100 USD`
Khmer: `បាយ 12000 រៀល` · `កាហ្វេ 2$` · `សាំង 20000៛` · `ប្រាក់ខែ 500$` · `ចំណូល 100 ដុល្លារ` · `ចំណាយ 15000 រៀល ម្សិលមិញ` (Khmer digits ០–៩ work too)

Every entry shows a draft with **Confirm / Change Wallet / Change Category / Change Date / Cancel**. Nothing is recorded before Confirm.

## Not registered (not implemented)

`/addwallet`, `/addgoal`, `/addbudget`, `/addrecurring`, `/simulate`, `/wrapped`, `/reminders` (use Finora Web) and `/scan`, `/voice`, `/assistant`, `/miniapp` (see TELEGRAM_IMPLEMENTATION_PLAN.md).
