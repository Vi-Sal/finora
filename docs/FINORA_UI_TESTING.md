# UI testing (Finora 2.0)

## Automated

| Suite | Command | Finora 2.0 coverage |
|-------|---------|---------------------|
| Frontend unit (Vitest) | `cd frontend && npm test` | `src/themes/appearance.test.ts` (9 tests): Glacier default, legacy `finora-theme` migration, corrupt-cache fallback, RetroPop disables glass, per-theme backgrounds, cache holds display settings only, a stale response can't overwrite a newer choice, `/me` snapshots ignored while saving, a failed save keeps the local choice, reduced motion stops background animation. `finance.test.tsx` checks `data-appearance`. |
| Backend (JUnit + Testcontainers) | `cd backend && ./gradlew test` | `AdminIT.appearanceIsPerAccountValidatedAndNeverFinancial`: defaults; partial PATCH with legacy columns in sync; `/me` includes appearance; another account is unaffected; 422 on bad input; reset; the admin can save; 401 when signed out; transaction count unchanged. `FinanceIT` checks the table count (54, including `user_appearance`). |
| Browser (Playwright, fixture) | `npm run e2e` | `e2e/appearance.spec.ts`: Studio, Glacier→RetroPop, background and dark mode, persistence after clearing localStorage and reloading, server state, no horizontal overflow at 390 px, back to Glacier restores its background, reset. Existing specs check light/dark (`data-appearance`), privacy persistence, horizontal overflow at 320–1440 px, and the admin console. |

## Results for this change

All run locally on 2026-12-13:

- `npm test`: 22 passed (4 files).
- `npx tsc --noEmit`: clean.
- `npm run build`: success.
- `./gradlew test bootJar`: 70 tests, 0 failures, 0 errors.
- `npm run e2e`: 7 passed, plus the new appearance spec run on its own (1 passed).

## Visual review

Screenshots were taken from the disposable fixture with synthetic users and sample transactions, never production data:

- every main page (dashboard, wallets, transactions, savings, budgets, Financial Health, Studio), mobile at 390 px, login and demo, in Glacier light, Glacier dark, RetroPop light and RetroPop dark;
- the admin dashboard, users and Studio in all four combinations.

A selection is in `docs/screenshots/finora-2/`. The e2e run also refreshed the existing `docs/*.png` screenshots in the 2.0 default look.

## Manual checks still recommended

- Real iOS Safari and Android Chrome (blur performance, safe areas).
- Screen reader pass and an axe audit (see `FINORA_ACCESSIBILITY.md`).
- Every background preset × light/dark; only the four combinations above were captured.
