# Finora — Project status

Reviewed and continued on 2026-11-29 after the Codex hand-off (single commit `ccdc653`).

## Where Codex stopped

Codex had delivered a working, largely complete Phase 1 application. The repository builds, and its own test suites passed when re-run from the original commit: 12/12 backend integration tests on PostgreSQL 16 (Testcontainers), 6/6 frontend unit tests, 2/2 Playwright end-to-end scenarios, and a clean Vite production build. What remained was a set of correctness and robustness defects, thin rule-based insights, a few missing workflows (wallet reconciliation, rate removal, a real spending heatmap), visual distance from the approved Glacier Glass reference, and missing continuity documentation (`CLAUDE.md`, `AGENTS.md`, status, plan, handover, financial rules).

External dependencies were never exercised against real services: Google OAuth with real credentials, the Supabase database, Supabase Storage receipts, and Render.

## Status definitions

COMPLETE: implemented and verified by automated tests or a real browser run. PARTIAL: works but a stated requirement is missing. MISSING: not implemented. BROKEN: implemented but incorrect. UNVERIFIED: implemented, not exercised. BLOCKED: needs an external credential or service.

## Feature status

| Module | Status | Frontend | Backend | Database | Tests | Identified issues | Required improvements | Priority |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Username/password sign-in with emailed one-time password | COMPLETE (email BLOCKED on Gmail app password) | Sign-in, sign-up, reset, forced change, change password | `PasswordAuth`, `PasswordChangeGate`, lockout, BCrypt | V5 columns on `users` | 2 integration + 1 E2E | — | Configure `MAIL_USERNAME`/`MAIL_PASSWORD` | P0 |
| Google OAuth2 / OIDC sign-in (optional) | UNVERIFIED | Login screen, session handling, expiry redirect | Spring Security OIDC, verified-email + allowlist, subject identity, session rotation, CSRF | `users.google_sub` unique | Provisioning, allowlist and CSRF tests pass | No real Google round trip performed | Run the checklist in `deployment.md` with real credentials | P0 (BLOCKED on credentials) |
| User provisioning, preferences, default categories | COMPLETE | Settings | `Identity.provision` | `users`, `user_preferences`, `categories` | Integration tested | — | — | — |
| Onboarding | COMPLETE | 5-step flow | `/onboarding` | — | E2E tested | Base currency was forced to equal the wallet currency | Fixed: separate base and wallet currency | — |
| Wallets | COMPLETE | Cards, trend, archive, adjust, reconcile | CRUD, archive guards, adjustments, reconcile | `wallets`, `wallet_balances` view | Integration + E2E | No reconciliation workflow; invalid type returned a generic 409 | Fixed: `POST /wallets/{id}/reconcile`, type validation | — |
| Transactions (income, expense, transfer, refund, fee) | COMPLETE | Quick add, list, filters, details, edit, duplicate, refund, reverse, CSV | Double-entry ledger, idempotency, per-user lock | `transactions`, `transaction_entries` | Integration + E2E | Search treated `%`/`_` as wildcards and ignored tags; list amounts unsigned; CSV lacked transfer/fee/tags/notes | Fixed | — |
| Cross-currency transfers and fees | COMPLETE | Agreed-rate field | Rate snapshot, fee as linked expense | NUMERIC(19,4)/(19,8) | Integration tested | — | — | — |
| Receipts | BLOCKED | Upload/list/download | Private Supabase Storage proxy with signature checks | `transaction_attachments`, deletion queue | Unit-level only | Needs storage credentials | Configure `SUPABASE_*` storage variables | P3 |
| Saving goals and allocations | COMPLETE | Goals, contributions, withdrawals, history, simulator, transfer & reserve | Reservation model, completion, idempotency | `saving_goals`, `saving_contributions`, `goal_balances` | Integration + E2E | Raising the target of a completed goal was rejected; enums not validated | Fixed | — |
| Goal cover images | PARTIAL | Built-in glacier cover only | `cover` limited to `glacier` | Check constraint | — | No custom image upload | Reuse receipt storage for covers | P3 |
| Budgets | COMPLETE | Overall/category/custom period, duplicate, rollover, alerts | Spending from `financial_activity` | `budgets` | Integration + E2E | Threshold/currency not validated | Fixed | — |
| Recurring transactions | COMPLETE | Rules, upcoming, confirm, skip, pause/resume, history | Materialisation, idempotent posting, opt-in auto-post | `recurring_transactions`, `recurring_occurrences` | Integration + E2E | One user's unexpected error stopped the scheduler for every user | Fixed: per-user isolation | — |
| Financial calendar | COMPLETE | Month, week, agenda | `/calendar` | — | Integration + E2E | — | — | — |
| Dashboard | COMPLETE | Metrics, comparisons, charts, safe-to-spend, budgets, upcoming, insights, privacy | `Reports.summary` | Views | Integration + E2E | Upcoming payments lacked amounts; recent list ignored the sign of adjustments | Fixed | — |
| Financial insights | COMPLETE | Titled, toned insight list | Six deterministic rules | — | New integration test | Only two rules existed | Fixed: spending change, saving-rate change, largest category share, budget threshold, goal behind schedule, bills vs cash | — |
| Analytics | COMPLETE | Overview, income, expenses, categories, savings, trends, heatmap, CSV | Server-side aggregation | — | Browser tour | Heatmap was a list of spending days | Fixed: calendar heatmap | — |
| Notifications | PARTIAL | Panel, read/unread, mark all | Budget, goal, recurring, monthly summary; dedupe keys | `notifications` | Integration tested | Preferences are a single on/off switch | Per-kind preferences | P3 |
| Settings and data export | COMPLETE | Profile, currency, timezone, default wallet, categories, rates, theme, privacy, exports, deletion | `/preferences`, `/users/me/export`, confirmed deletion with fresh sign-in | — | Integration + E2E | Exchange rates could not be removed | Fixed: `DELETE /exchange-rates/{id}` | — |
| Light / dark / system themes | COMPLETE | All pages | Persisted preference | — | Browser tour (both themes, 9 pages) | — | — | — |
| Finora 2.0 themes (Glacier Liquid Glass, RetroPop), wallpapers, glass, mascots, Appearance Studio | COMPLETE (local) | All user and admin pages, auth, demo | `/account/appearance`, V13 `user_appearance` | V13 not applied to Supabase | Unit (9), AdminIT, Playwright `appearance.spec.ts`, screenshots in 4 theme/mode combinations | See `FINORA_2_UI_UX_REVIEW.md` | axe/screen reader audit, real devices | P2 |
| Responsive layout | COMPLETE | Sidebar, bottom nav, sheets | — | — | No overflow on 9 pages at 320–1920 px | Mobile nav let chart colours bleed through | Fixed | — |
| Glacier Glass visual design | COMPLETE | Frosted surfaces, glacier backdrop, brand gradient | — | — | Visually reviewed | Surfaces were near-opaque white on a flat background | Fixed: refinement layer in `app.css` | P2 follow-ups in plan |
| PWA | UNVERIFIED | Manifest, icons, service worker, offline page | — | — | Offline page covered by E2E | Not installed on a physical device | Install test on iOS/Android | P3 |
| Supabase PostgreSQL | COMPLETE (connected 2026-11-29, V1–V5 applied) | — | Flyway V1–V4, schema guard, `ddl-auto: validate` | Not inspected | — | No database password available in this environment | Run the migration checklist in `deployment.md` | P0 (BLOCKED) |
| Docker / Render single deployment | See handover | — | Multi-stage Dockerfile, `render.yaml` | — | — | — | Deploy only with approval | — |

## Finora Bot (Telegram)

| Module | Status | Notes |
| --- | --- | --- |
| Webhook, inbox, outbox, local polling | COMPLETE | Integration tested; live polling verified with the real bot |
| Account linking with web approval | COMPLETE | Integration tested; live link pending your test |
| Natural-language entry (en/km), drafts, confirmation | COMPLETE | 6 parser test groups, 7 bot integration tests |
| Wallets, transfers, goals, budgets, reports, bills, calendar, alerts | COMPLETE | Text reports |
| Permissions, preferences, privacy, quiet hours, summaries | COMPLETE | Summaries require Render to be awake or an external scheduler |
| Production webhook on Render | BLOCKED | Needs deployment URL and token rotation |
| Receipt OCR, voice, AI assistant, Mini App, Wrapped, chart images | NOT STARTED / DISABLED | No provider configured; permissions cannot be enabled |

## Security review summary

No credentials are committed (scanned tracked files); `.env` and `.idea/` are ignored. Every financial query is owner-qualified, and composite foreign keys tie child records to the same user. User identity comes only from the session principal. CSRF is enforced; Actuator exposes health only; API docs require a session; the service worker caches public shell assets only; CSV cells are guarded against formula injection; responses for `/api/**` are `no-store`. One low-severity issue remains open: login throttling keys on the forwarded client address, which a client can influence behind a proxy. It only rate-limits sign-in initiation.
