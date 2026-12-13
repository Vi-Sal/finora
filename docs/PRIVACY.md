# Privacy notes

## Administrator access (Finora 1.8)

Finora has one platform administrator who supports accounts. The administrator can see:
- your profile (name, username, account status, language, time zone)
- masked contact and Telegram identifiers
- account security metadata (dates, session devices)
- **aggregate** financial summaries: totals per currency, counts and monthly trends

**What the administrator can't see:** transaction titles, notes, receipts, merchants, passwords or codes.

**What the administrator can't do:**
- create, edit or delete your financial records
- sign in as you
- set your password

**Audit:** every look at your individual financial summary, and every action on your account, is recorded in an audit log that can't be edited or deleted. Platform-wide rankings use your recorded totals and are visible only to the administrator.

## Profile photo (Finora 1.10)

When you register or use Finora Bot, Finora copies a small version of your **current Telegram profile photo** (only if Telegram shows it to the bot) and uses it as your avatar. The administrator sees it next to your name in the console. Only the image is stored, never a Telegram link. If you remove your Telegram photo or hide it, Finora removes its copy at the next check. Turn off **Settings → Profile → Use my Telegram photo** to delete the stored copy at once and stop further copies; your initials are shown instead.

## Financial Health

Finora stores private assessments based on your recorded financial information and optional settings. Your reports and scores are available through your authenticated personal account. Administrators can see aggregate results for sufficiently large cohorts grouped by policy, date and reporting currency. Opt-in Telegram reminders contain a link to Finora.
