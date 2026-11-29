# Finora — Implementation plan

Items marked ✅ were completed on 2026-11-29. Open items are ordered by priority.

## P0 — Security, financial correctness, compilation, data integrity

- ✅ Isolate recurring scheduler failures per user so one account cannot halt posting for others.
- ✅ Escape `%`, `_` and `\` in transaction search; include tags in search.
- ✅ Reject unsupported wallet types, goal frequencies/statuses, currencies, recurrence frequencies and budget thresholds with field-level 422 errors instead of generic 409s.
- ✅ Show each movement's real direction (adjustments and reconciliations could be either sign).
- ⏳ BLOCKED: connect to Supabase, back up, inspect the existing schema, and let Flyway apply V1–V4 (see `deployment.md`). Requires `DATABASE_PASSWORD`.
- ⏳ BLOCKED: one real Google OAuth round trip (allowed account, denied account, logout → 401). Requires Google client credentials.

## P1 — Missing core features

- ✅ Wallet reconciliation (`POST /wallets/{id}/reconcile`) that posts only the difference as an auditable adjustment.
- ✅ Deterministic insights covering all six specified rules.
- ✅ Separate base currency from first-wallet currency in onboarding.
- ✅ Remove exchange rates (posted transactions keep their snapshots).
- ✅ Completed goals reopen when their target is raised.
- ✅ Calendar spending heatmap.
- ✅ CSV export includes destination, fee, tags and notes.

## P2 — UI/UX, responsiveness, experience

- ✅ Glacier Glass refinement layer: glacier backdrop, frosted surfaces, brand gradient actions, raised mobile quick-add, reduced-transparency fallback.
- ✅ Signed, colour-coded amounts in transaction lists; upcoming payments show amounts; insights show titles and tone.
- ✅ Wallet cards show available (unreserved) balance and stay compact.
- Open: wallet icon picker beyond `Wallet`/`Landmark`; category icons in lists.
- Open: wallet action row on cards could collapse into a menu on narrow widths.
- Open: timed five-second entry study on a real phone; assistive-technology review.

## P3 — Performance, documentation, extras

- ✅ `CLAUDE.md`, `AGENTS.md`, `PROJECT_STATUS.md`, `financial-rules.md`, `HANDOVER.md`.
- Open: persistent sessions (Spring Session JDBC with a new Flyway migration) so Render restarts do not sign users out.
- Open: per-kind notification preferences.
- Open: custom goal cover upload through the private storage path.
- Open: stream very large CSV/JSON exports instead of building them in memory.
- Open: the balance-trend query computes per-day correlated sums; fine for personal volumes, revisit above ~10k entries per user.
- Open: harden login throttling to use the proxy-appended client address.
