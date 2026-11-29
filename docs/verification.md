# Finora implementation and verification

**Latest run — November 29, 2026:** backend 17/17 (Testcontainers PostgreSQL 16), frontend 7/7, strict TypeScript and Vite build, Playwright 2/2 in Chrome, a visual tour of 9 pages in light and dark themes with no console errors and no horizontal overflow at 320–1920 px, and a production Docker image smoke test (prod profile, Flyway V1–V4). Google OAuth with real credentials and the Supabase database remain unverified. See [project status](PROJECT_STATUS.md) and [handover](HANDOVER.md).

The original Codex verification follows.


Reviewed on November 26, 2026. The local verification runs used disposable PostgreSQL 16 databases. The supplied Supabase project has not been migrated from this checkout.

| Check | Result |
| --- | --- |
| Strict TypeScript and Vite production build | Passed. React assets are bundled into the executable Spring Boot JAR. |
| JUnit and PostgreSQL Testcontainers | 12 tests passed with zero failures, errors or skips. Coverage includes Google profile provisioning and allowlist rejection, user isolation, CSRF, ledger posting, editing, reversal, partial refunds, fees, currency precision, missing rates, concurrent debits, allocation limits, atomic transfer-and-reserve, budget alerts and recurring deduplication. |
| Vitest and React Testing Library | 6 tests passed for monetary presentation, login, theme persistence, privacy, date filtering and recoverable errors. |
| Playwright with desktop Chrome | Both smoke scenarios passed. The authenticated scenario used a test-only session with the real API and PostgreSQL. It covered onboarding, an expense, transfer, goal contribution, simulator, budget, recurring confirmation, CSV export, refresh, themes, privacy, mobile navigation and the offline screen. |
| Responsive layout | Browser checks covered 320, 375, 390, 430, 768, 1024, 1440 and 1920 pixels. |
| Flyway | Versions 1–4 applied. The isolated schema contained 19 application and operational tables, 59 indexes and 120 constraints. Counts for indexes and constraints include Flyway metadata. See [database model](database.md). |
| Docker runtime | The non-root image served the SPA and API on the configured port. Health passed and wallet data survived an application restart. Missing assets and the test-only login route returned 404. Private API reads without a session returned 401. |
| Authentication | Verified Google authorization redirect, callback origin, scopes, state, nonce and production session cookie attributes. A real Google consent/callback round trip remains pending. |
| OpenAPI | An authenticated integration test retrieved the specification and verified the transaction path. See [API inventory](api.md). |

## Remaining production checks

The checkout has no configured GitHub remote or live database and OAuth secrets. GitHub publication, production Google sign-in, Supabase migration, provider-backed receipt upload/download, and a live Render deployment remain pending. Follow the [deployment guide](deployment.md) for exact environment values, callback URLs and post-migration queries. Configure secrets through the deployment environment. The real database should be inspected and backed up before first startup.

Chrome verified responsive rendering and offline behavior. Physical iOS/Android installation, assistive-technology review, and a timed five-second transaction-entry study remain unverified. Screenshots show the separate demo workspace or records entered in the disposable browser fixture.

## Product limits

- The app uses manual wallet records and manually supplied exchange rates. A missing historical rate leaves affected reports unavailable.
- Goal covers support the supplied glacier artwork. Uploading a custom goal photo is outstanding. Receipt attachments use a separate private storage integration.
- The simulator reports completion within its selected projection horizon. Individual summary metrics have different comparison and drill-down coverage.
- CSV and full-account exports are assembled in memory. Very large exports have not been load-tested.
- Receipt validation checks size, signatures, declared media type and ownership. Provider failure recovery and restores from actual hosted backups have not been exercised.
- Sessions expire on process restart. Recurring catch-up resumes from stored dates. Schedule processing and financial writes require connectivity.
