# Financial Health architecture

The same Spring scoring policy serves personal APIs, Telegram and persisted observations consumed by aggregate analytics. `HealthData` combines owner-qualified PostgreSQL projections with the existing `Reports` ledger totals. `HealthService` owns evaluation, calculation state, observations and achievements. Simulations build an independent input record and run the same policy in a read-only API transaction.

Committed finance events schedule a recalculation. The bounded job and on-demand reads use the same user lock and transaction. A fresh daily result is reused until an event marks it due or the user’s timezone reaches a new day. The first observed daily result is immutable. After a month closes, the observed month-end snapshot is copied to a finalized report. A month with no recorded month-end observation remains a gap.

The authenticated React shell gets its menu from `/auth/me`. The user page has overview, history, simulation, reports, achievements and settings. A dashboard card queries the same backend. The administrator shell renders only aggregate output grouped by month, currency and policy.
