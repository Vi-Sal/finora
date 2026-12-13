# Finora

**Your money. Your goals. Your future.**

Finora is a personal finance web application for USD and Cambodian riel. Each account (username and password, verified through Telegram) has its own wallets, signed ledger, budgets, saving allocations, recurring schedules and preferences. A new personal workspace starts empty. The separate **Explore demo** option opens a read-only set of illustrative records.

![Finora sign-in screen](docs/login.png)

[Personal dashboard screenshot](docs/dashboard.png) · [Dashboard demo screenshot](docs/dashboard-demo.png) · [Mobile dashboard screenshot](docs/mobile.png) · [Approved design reference](docs/design-reference.png)

## Run locally

Install Java 21, Node 22.12+ with npm, and Docker for the PostgreSQL integration tests. The repository includes the Gradle 8.14.3 wrapper. Put secrets in the ignored root `.env` file.

```sh
cp .env.example .env
```

Fill in the PostgreSQL password, `JWT_SECRET`, `AUTH_OTP_HMAC_SECRET` and a Telegram bot token (use a separate test bot locally). Quote shell-special characters in values if sourcing the file. For Vite development use `APP_BASE_URL=http://localhost:8080` and `FRONTEND_URL=http://localhost:5173`. The Vite proxy must use the same hostname so that the browser sends the session cookie to both local ports.

In the first terminal, from the repository root:

```sh
set -a
. ./.env
set +a
cd backend
./gradlew bootRun
```

In a second terminal:

```sh
cd frontend
npm ci
npm run dev
```

Open [Finora on Vite](http://localhost:5173). With only the frontend running, [the read-only demo](http://localhost:5173/demo) works without credentials. The backend uses port 8080 by default. See [deployment](docs/deployment.md) before connecting an existing database.

## Features

| Area | Available workflows |
| --- | --- |
| Wallets and ledger | Open wallets, record and reconcile balances, transfer across currencies, record transfer fees, refund income or expenses, edit, duplicate, reverse, search, group, paginate and export transactions. |
| Dashboard | Period and wallet filters, historical income and expense reporting, current liquid balances, savings, budgets, recent activity, upcoming obligations, rule-based insights and an inspectable safe-to-spend estimate. |
| Planning | Reserve actual wallet funds for goals, release allocations, review history, simulate saving schedules, set custom budget periods and roll unused funds into next-month copies. |
| Schedule | Daily through yearly recurrence, custom intervals, confirmation reminders, opt-in automatic posting, pause/resume, skip, month, week and agenda calendar views. |
| Analytics | Cash flow, daily and monthly wallet balances, category drill-down, wallet allocation, calendar-day and weekday spending, largest expenses and comparisons. |
| Preferences | Profile, privacy, appearance, timezone, default wallet, exchange rates, category management, read/unread notifications, financial exports and confirmed account deletion. |
| PWA | Installable manifest and icons, mobile bottom navigation, public asset caching and an offline screen. |
| Receipts | Optional private Supabase Storage with authenticated upload and download. Storage configuration and provider checks are described in the deployment guide. |

## Architecture

```mermaid
flowchart LR
    Browser["React PWA"] -->|HTTPS| Spring["Spring Boot modular monolith"]
    Spring <-->|Bot API: codes, notices| Telegram["Telegram (Finora Bot)"]
    Spring -->|JDBC over TLS| PG["Supabase PostgreSQL · finora schema"]
    Spring -->|Optional private receipts| Storage["Supabase Storage"]
    Future["Future Flutter client"] -. versioned DTOs .-> Spring
```

The frontend uses strict TypeScript, Vite, Tailwind, shadcn-style Radix UI components, Motion, Recharts, Lucide, React Router, TanStack Query, Zustand, React Hook Form, Zod and date-fns. The Java 21 backend uses Spring Boot 3.5, MVC, Security, OAuth2 Client, Data JPA, Hibernate, JDBC reporting projections, Flyway, HikariCP, Actuator and SpringDoc. Backend operations enforce ownership and calculate financial results independently of the browser.

| Directory | Contents |
| --- | --- |
| `frontend/src/features` | Auth, onboarding, dashboard and financial screens |
| `frontend/src/components` | Glacier Glass UI, forms, charts and feedback |
| `frontend/public` | Brand assets, PWA manifest, offline page and service worker |
| `backend/src/main/java/com/finora` | Domain modules and shared security, configuration and error handling |
| `backend/src/main/resources/db/migration` | Ordered PostgreSQL schema migrations |
| `backend/src/test`, `frontend/e2e` | Disposable database integration tests and browser smoke tests |
| `docs` | Design assets, screenshots, architecture, schema, APIs and deployment |

## Build and test

```sh
(cd frontend && npm ci && npm test && npm run build)
(cd backend && ./gradlew test bootJar)
docker build -t finora:local .
docker compose up --build
```

The JAR is `backend/build/libs/finora.jar`. Build the frontend before a local JAR so Gradle copies the current assets. The Dockerfile performs both builds automatically. For a local bundled JAR leave `FRONTEND_URL` empty. Install the PWA using the browser’s install command or **Share → Add to Home Screen** on iOS. Installation needs HTTPS or a localhost secure context.

With Docker running, the browser suite can exercise the actual backend, including Telegram registration, without Telegram or Supabase credentials:

```sh
(cd frontend && npm ci && npm run build)
(cd backend && ./gradlew browserFixture)
```

In another terminal:

```sh
cd frontend
npx playwright install chromium
npm run e2e
```

The fixture binds to 127.0.0.1:18080, creates a disposable PostgreSQL container and provides a test-classpath-only session endpoint. Stop the fixture with Ctrl+C. To use a locally installed Chrome, set `CHROME_PATH` to its executable. Tests recreate the screenshots in `docs/`. They never use the configured Supabase project.

## Setup and operations

- [Environment, Supabase migration, Render deployment and troubleshooting](docs/deployment.md)
- [RBAC](docs/RBAC_ARCHITECTURE.md), [administrator console](docs/ADMIN_USER_MANAGEMENT.md), [admin API](docs/ADMIN_API.md), [admin sign-in](docs/ADMIN_AUTHENTICATION.md), [provisioning](docs/ADMIN_PROVISIONING.md), [analytics](docs/ADMIN_FINANCIAL_ANALYTICS.md), [metric definitions](docs/FINANCIAL_METRIC_DEFINITIONS.md), [audit logs](docs/ADMIN_AUDIT_LOGS.md), [admin security](docs/ADMIN_SECURITY.md), [privacy](docs/PRIVACY.md)
- [Authentication architecture](docs/AUTHENTICATION_ARCHITECTURE.md), [API](docs/AUTHENTICATION_API.md), [security](docs/AUTHENTICATION_SECURITY.md), [migration](docs/AUTHENTICATION_MIGRATION.md), [Telegram registration](docs/TELEGRAM_REGISTRATION.md), [database migrations](docs/DATABASE_MIGRATIONS.md)
- [Financial definitions, concurrency, security and future Flutter integration](docs/architecture.md)
- [Database model, ER diagram, migration and recovery](docs/database.md)
- [API routes, contracts and interactive documentation](docs/api.md)
- [Verification results and remaining limitations](docs/verification.md)
- [Financial rules](docs/financial-rules.md) · [Project status](docs/PROJECT_STATUS.md) · [Implementation plan](docs/IMPLEMENTATION_PLAN.md) · [Development handover](docs/HANDOVER.md)
- Agent guidance for Claude Code and Codex: [CLAUDE.md](CLAUDE.md) and [AGENTS.md](AGENTS.md)


## Themes and personalization (Finora 2.0)

Choose **Glacier Liquid Glass** (default) or **RetroPop** in light, dark or system mode, pick a wallpaper per theme, tune glass intensity, illustrations, motion, density and sidebar behaviour, and hide balances by default — all in **Settings → Appearance Studio** (`/settings/appearance`). Choices follow your account across devices. See [appearance settings](docs/FINORA_APPEARANCE_SETTINGS.md), [design system](docs/FINORA_DESIGN_SYSTEM.md) and [theme architecture](docs/FINORA_THEME_ARCHITECTURE.md).

![Glacier Liquid Glass dashboard](docs/screenshots/finora-2/glacier-light-dashboard.png) ![RetroPop dashboard](docs/screenshots/finora-2/retropop-light-dashboard.png)

## Financial Health Intelligence

Find Financial Health in the personal menu after V11. The dashboard shows assessment status and coverage, with detailed indicators, simulation, emergency fund settings and recorded history in the feature page. See the [scoring model](docs/FINANCIAL_HEALTH_SCORING_MODEL.md), [deployment guide](docs/FINANCIAL_HEALTH_DEPLOYMENT.md) and [Telegram commands](docs/FINANCIAL_HEALTH_TELEGRAM.md).
