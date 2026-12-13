# Finora — agent guide (AGENTS.md, kept identical to CLAUDE.md)

Finora ("Your money. Your goals. Your future.") is a personal finance web app for USD and KHR: wallets, a double-entry ledger, transfers, saving goals, budgets, recurring payments, calendar, analytics and rule-based insights. Phase 1 is a responsive React PWA; a Flutter client will later use the same `/api/v1` REST API.

Read `docs/HANDOVER.md` first for current status and next tasks.

## Stack

- Frontend (`frontend/`): React 19, TypeScript (strict), Vite 7, Tailwind 4, Radix/shadcn-style primitives, Motion, Recharts, Lucide, React Router 7, TanStack Query 5, Zustand, React Hook Form, Zod.
- Backend (`backend/`): Java 21, Spring Boot 3.5 (MVC, Security, WebSocket, Data JPA, JDBC; Nimbus JOSE for JWT cookies; Argon2id via BouncyCastle; libphonenumber), Flyway, HikariCP, SpringDoc, Actuator, Gradle 8.14 wrapper.
- Database: Supabase PostgreSQL, dedicated `finora` schema owned by Flyway.
- Deployment: one Docker image (Vite build → bundled into the Spring Boot JAR) → one Render web service.

## Layout

- `backend/src/main/java/com/finora/<module>/` — one package per domain (`transaction`, `wallet`, `saving`, `budget`, `recurring`, `dashboard`, `analytics`, `calendar`, `notification`, `user`, `security`, `config`, `common`).
- Data access is mostly SQL through `common/Db.java` (`JdbcClient`) with owner-qualified queries; JPA maps only `users` for validation.
- `backend/src/main/resources/db/migration/` — Flyway migrations.
- `frontend/src/features/<page>/`, `components/{glass,forms,charts,ui}`, `services/api.ts`, `styles/app.css`.
- `docs/` — architecture, database, API, deployment, financial rules, status, plan, handover, design reference.

## Non-negotiable rules

- Money is `BigDecimal` / `NUMERIC`; never float or double. JSON decimals are strings. Format in the browser with `utils/format.ts`.
- Follow `docs/financial-rules.md`. Transfers, opening balances, adjustments and saving allocations are not income or expenses; fees are expenses. Never combine USD and KHR without a rate; never overwrite historical rate snapshots.
- Authentication (Finora 1.7, owner decision 2026-11-29): native username + password (Argon2id, 8–128 chars) with Telegram as the identity and recovery channel. No Google, no email. Registration: profile (full name + any free username; it need not match Telegram) → `t.me/FinoraPeronalFinanceBot?start=reg_…` → confirm in the bot → 6-digit code in the private chat → password (state machine in `security/Registration.java`, bot side `telegram/TelegramIdentity.java`). Forgot password uses a Telegram code (`security/Recovery.java`); there are no backup recovery codes (owner decision). Pre-1.7 accounts have `auth_migration_required` and must upgrade through `/auth/migration/*`, keeping the same user id. Codes and tokens are stored only as HMAC (`AUTH_OTP_HMAC_SECRET`), never logged, never queued in the outbox, never sent to the alert channel. Docs: `docs/AUTHENTICATION_*.md`.
- Sessions are stateless JWTs in HttpOnly cookies (owner decision): `FINORA_ACCESS` (HS256, 15 min, path `/`) and `FINORA_REFRESH` (path `/api/v1/auth`, SameSite=Strict, 30 days with "keep me signed in", else browser-session + 12 h). Both carry `sid` → a row in `auth_sessions`, checked on every request, so revocation is immediate. Refresh tokens are stored as SHA-256 hashes and rotate on every use; reuse outside a 60 s race window revokes all of the user's sessions. One active device per user: signing in revokes the others. CSRF uses an HttpOnly cookie token (`FINORA_CSRF`) fetched from `/auth/csrf`. Code: `security/Tokens.java`, `JwtCookieFilter.java`, `SessionApi.java`, migration `V6__token_sessions.sql`. Never put tokens in localStorage or response bodies. `JWT_SECRET` (≥32 bytes) is required in prod.
- Every query is scoped to `db.user()` from the session (`FinoraPrincipal` from the JWT; `OidcUser` only in tests). Never accept a user ID from the client.
- Transactions are edited in place and deleted permanently (owner decision); always keep the before-snapshot in `audit_logs.details` and run `validateBalances` before commit.
- Financial writes call `db.lock(user)`, run in one `@Transactional` boundary, and use `Idempotency-Key` for postings.
- Migrations: never edit an applied file (V1–V15). Add `V16__...` and later, non-destructive only. No drops, truncates or resets. Hibernate runs `ddl-auto: validate`.
- Never connect destructive tests to Supabase. Tests use Testcontainers.
- No secrets in the repo. Configuration comes from environment variables (`.env.example`).
- Keep Glacier Liquid Glass as the default theme (evolved from `docs/design-reference.png`), the logo in `frontend/public/brand/`, and the brand tokens at the end of `styles/app.css`. RetroPop is the second theme (see the Finora 2.0 section).
- Don't add Redis, Kafka, microservices or a separate frontend host. Don't migrate to Next.js.

## Administration and RBAC (Finora 1.8)

- Roles USER and ADMIN are mutually exclusive (`user_roles`, one row per user; single ADMIN enforced by a unique index; new users get USER from the backend and a trigger). Permissions and menus live in the database; `/auth/me` returns `role`, `permissions`, `menus` and `default_route`, and the React shells render navigation from it (`app/navigation.tsx`). Don't hardcode menu lists.
- `/api/v1/admin/**` is ADMIN only with `@PreAuthorize` permissions; every other `/api/**` is USER only. The administrator must never change financial data: don't add admin financial mutation endpoints, don't inject financial services into `admin/`, keep `Db.lock`'s guard, and use read-only transactions for admin analytics. Admin sign-in is password + Telegram code (`AdminLogin`); sensitive actions call `requireStepUp()` and `AdminAudit`. Account deletion by the admin is logical (status DELETED), never a row delete.
- Global categories (Finora 2.1, `admin/AdminCategories.java`, `category/GlobalCategories.java`, permission `CATEGORY_GLOBAL_MANAGE`): the admin maintains `global_categories`; each USER account gets its own linked copy in `categories` (`global_category_id`) so owner-qualified foreign keys are unchanged. This is reference data only: never read or write amounts, transactions or balances there, never delete (archive only), and audit every change. Users can favourite a global copy but not rename or archive it. See `docs/GLOBAL_CATEGORIES.md`.
- Docs: `docs/RBAC_ARCHITECTURE.md`, `ADMIN_*.md`, `FINANCIAL_METRIC_DEFINITIONS.md`, `PRIVACY.md`.

## Live updates

- `/api/v1/live` (Spring WebSocket, `live/LiveUpdates.java`) pushes "changed" signals — never data — after commit. `Db.audit` publishes `FinanceChanged` for every ledger change (any origin); `live/WebChanges.java` covers other successful web writes. A new kind of change made outside a web request (bot, scheduler) must call `db.audit` or `db.changed` so open pages refresh. The client hook is `services/live.ts` (debounced `invalidateQueries`, reconnect with back-off, toast for Telegram changes).

## Telegram (Finora Bot)

- Package `backend/src/main/java/com/finora/telegram`; docs `docs/TELEGRAM_*.md`. Bot username `FinoraPeronalFinanceBot` (registered spelling).
- The bot never writes financial SQL: it runs the shared services through `TelegramActor` (linked user's security context, `transactions.source=TELEGRAM`). Every mutation is a draft confirmed via `telegram_pending_actions` (code + version + idempotency key).
- Inbox/outbox tables make webhook delivery durable and idempotent. Local development uses `TELEGRAM_MODE=polling`; production uses the webhook.
- New commands go into `TelegramBot.COMMANDS` (drives /help and setMyCommands) with a permission; add texts to both `messages_en.properties` and `messages_km.properties`. Parser rules and tests: `TransactionTextParser` / `TransactionTextParserTest`.
- Never log Telegram URLs (they contain the token).

## Commands

```sh
# Frontend
cd frontend && npm ci && npm test && npm run build

# Backend (Docker must be running for Testcontainers)
cd backend && ./gradlew test bootJar

# Browser fixture: real API, disposable Postgres and a simulated Telegram on 127.0.0.1:18080
cd frontend && npm run build && cd ../backend && ./gradlew browserFixture
cd frontend && CHROME_PATH="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" npm run e2e

# Production image
docker build -t finora:local .
```

## Known limitations

Receipts need Supabase Storage variables. Goal covers are limited to the built-in glacier image. Telegram re-linking (switching to another Telegram account) is not built yet. See `docs/PROJECT_STATUS.md`.

## Financial Health (Finora 1.9)

- V11 adds Financial Health permissions, menus, settings, calculation state and observed snapshots. V12 (Finora 1.10) adds `user_avatars`; V13 (Finora 2.0) adds `user_appearance`; V14 (Finora 2.1) adds `global_categories` and V15 turns the original default categories into built-in globals (new accounts are seeded from active globals in `Identity.seedDefaults`). Use V16 or later for subsequent schema changes.
- Keep one scoring policy in `financialhealth/HealthPolicy.java`. Simulations are read-only. Preserve historical observations and their policy/FX assumptions. Administrator endpoints are cohort-only.
- See `docs/FINANCIAL_HEALTH_ARCHITECTURE.md` and `docs/FINANCIAL_HEALTH_SCORING_MODEL.md`.

## Telegram profile photos (Finora 1.10)

- `telegram/TelegramAvatars.java` copies the user's current Telegram profile photo (`getUserProfilePhotos` → `getFile` → `TelegramApi.download`, ≤512 KB, JPEG/PNG magic bytes checked) into `user_avatars`. Triggers: after registration/migration commit, bot activity when the last check is over a day old, and a 3-hourly sweep (50 linked users, weekly). Best effort on a single background thread.
- Never store or return Telegram file URLs (they contain the bot token). Serve bytes only: `GET /api/v1/account/avatar` (own) and `GET /api/v1/admin/users/{id}/avatar` (`USER_VIEW`, USER targets only). Both are private-cached and versioned by `avatar_version` (`?v=`), which `/auth/me` and admin user payloads include.
- `users.use_telegram_photo` (toggle in Settings, `PATCH /api/v1/account/avatar-preference`): off deletes the stored copy and stops fetching. Frontend uses `components/ui/avatar.tsx`, which falls back to initials.

## Themes and appearance (Finora 2.0)

- Two themes, Glacier Liquid Glass (default, `GLACIER`) and RetroPop (`RETRO_ARCADE`), each light/dark/system. CSS selects on `<html>` attributes: `data-theme` (glacier|retropop), `data-appearance` (light|dark, not `data-theme`), `data-glass`, `data-background`, `data-illustrations`, `data-bg-motion`, `data-reduce`, `data-density`, `data-privacy`. Components must not branch on theme for colours; use tokens in `styles/themes.css` (charts use `var(--chart-*)`).
- Store `src/themes/appearance.ts` (instant apply, localStorage cache `finora-appearance` with display settings only, sequence-guarded saves). `public/appearance.js` paints the cached theme before React; keep it in step with `applyToDocument`. Appearance Studio is `features/appearance/AppearanceStudio.tsx` at `/settings/appearance` and `/admin/settings/appearance`.
- API `GET/PATCH /api/v1/account/appearance`, `POST /reset` (`user/Appearance.java`), included in `/auth/me`. It is a display setting: it must not call `db.lock` (the admin uses it too) or touch financial tables. It keeps `user_preferences.theme/dashboard_layout/privacy/reduced_motion` in sync.
- Mascots (`components/theme/Illustrations.tsx`) are original rubber-hose SVGs, always `aria-hidden`; never add copyrighted game characters, logos or sprites. Backgrounds are CSS/inline SVG only, no external images.
- Docs: `docs/FINORA_THEME_ARCHITECTURE.md`, `FINORA_DESIGN_SYSTEM.md`, `FINORA_APPEARANCE_SETTINGS.md` and the other `FINORA_*.md`.
