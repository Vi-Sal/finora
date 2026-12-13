# Finora 2.0 — UI/UX review

This review was done on branch `finora/2.0-design`, starting from Finora 1.10 (`3147657`). Every finding below was seen in the app or confirmed in the code. Screenshots came from the disposable browser fixture (`./gradlew browserFixture`) with synthetic users and sample data.

## Findings before 2.0, and what was done

| # | Finding | Evidence | Resolution |
|---|---------|----------|------------|
| 1 | The background was a flat colour, so the "glass" cards had nothing to refract and looked like plain white panels. | Before screenshots; `app.css` had one `--app-bg`. | Added an ambient layer (`FinoraAmbientBackground`): CSS orbs, SVG ribbons and frost. The glass tokens now depend on intensity. |
| 2 | "Keep me signed in" was misaligned on the login card: the checkbox sat far from its label, and the label wrapped into a narrow column. | `.login-form input { width: 100% }` also stretched the checkbox to the label's full width. | The rule now skips checkboxes and radios; base `input[type=checkbox]` has `padding: 0; flex: none`. |
| 3 | A stray divider appeared above **Financial Health** in the sidebar. | `.sidebar nav a:last-child` added a top border. When Financial Health became the last menu item, the divider moved to it. | The divider is keyed to the Settings link (`a[href="/settings"]`) and drawn with a pseudo-element, so it stays straight next to rounded items. |
| 4 | The administrator's light/dark toggle failed with 403. | `PATCH /preferences` calls `db.lock`, which refuses the ADMIN role by design. | Appearance goes through the new `PATCH /account/appearance`, which is not a financial write and does not lock. The admin console uses it. |
| 5 | Chart colours were hard-coded hex values and ignored the theme. | `FinanceChart.tsx`, `admin/charts.tsx`. | Charts use `var(--chart-*)` tokens defined per theme and mode. |
| 6 | The Financial Health widget sat above the total balance on the dashboard. | `Overview.tsx` order. | It now renders after the metric cards (`afterMetrics`). The balance is first. |
| 7 | When privacy mode was on, amounts flashed at startup until `/preferences` loaded. | `useUI.privacy` started `false`. | Privacy starts from the cached `hide_balances_by_default`, and `appearance.js` sets `data-privacy` before first paint. |
| 8 | The mobile bottom nav had no route to Financial Health. | `App.tsx` bottom nav. | Health replaces Savings in the bottom nav when the user's menus allow it. Savings stays in *More*. |
| 9 | There was no pre-paint theme on the login screen beyond light/dark, so a future theme would flash. | `public/appearance.js` 1.x. | Rewritten to apply theme, mode, glass, background, density, motion and privacy before React. |
| 10 | Settings mixed display options (density, reduced motion) with account options. | `Settings.tsx`. | Display options moved to **Appearance Studio** (`/settings/appearance`). Settings links to it. |

## Issues found and fixed during the 2.0 build

These came up while verifying the new themes; each was fixed and re-checked in screenshots.

- The `/settings/appearance` deep link returned 404: the route was missing from the SPA forwarding list in `config/Web.java`.
- RetroPop's tactile button style leaked onto table rows, chart legends and the mobile *More* button. The style is now opt-in by class.
- White text on RetroPop blue `#2986b8` failed WCAG AA. Added `--retro-blue-ink #1e6a93` for the sidebar, primary buttons, balance card and auth scene.
- A decorative dot overlapped the header, and the search field had a double border in RetroPop.
- RetroPop admin console: the *Admin Console* badge and *Sign out* were unreadable on the blue sidebar.
- Chrome's native select clipped Plus Jakarta Sans descenders ("Any Telegram"). RetroPop selects now draw their own chevron as an inline SVG data URI; the CSP already allows `data:` images.
- The Glacier mobile topbar used negative side margins and caused sideways scrolling at 320–390 px. The e2e overflow check caught it.
- The topbar privacy button had briefly become session-only. That would have removed 1.x behaviour, so it persists to the account again; the e2e test checks this after a reload.

## Not changed

- No financial logic, formulas, ledger records or Financial Health scoring were touched. The appearance endpoint writes only `user_appearance` and display columns of `user_preferences`, and an integration test checks that the transaction count is unchanged.
- The page structure, routes and navigation data (database-driven menus) are unchanged.

## Open items

- No automated accessibility audit (axe or Lighthouse) was run. See `FINORA_ACCESSIBILITY.md`.
- No real-device testing (iOS Safari or Android Chrome); verification used desktop Chrome at phone viewport sizes.
- Calendar, Recurring and Analytics got the theme tokens but no page-specific mascot or hero treatment.
