# Financial Health implementation plan

The checkout is based on Finora 1.8. V10 owns RBAC and dynamic navigation, native Telegram-backed authentication uses JWT cookies, and Telegram commands share owner-scoped services. The older handover still describes OAuth and earlier migration numbers. V1–V10 remain the migration baseline.

Use the posted financial activity view, historical-rate conversion, budget projections, wallet ledger balances, savings allocations and recurring occurrences. Current balances require current FX and completed periods require historical transaction FX. Avoid joining nested budget scopes or counting reserved funds twice. Current ledger records cannot reconstruct an immutable past assessment after an in-place edit or deletion.

Add V11 for owner-scoped health configuration, reviews, calculation state, immutable dated snapshots and achievements. Centralize the versioned scoring policy, then wire personal APIs and navigation, snapshots and simulation, Telegram, downloadable reports and aggregate-only admin APIs. Reuse existing authorization and change events. Verify against isolated PostgreSQL and preserve the existing deployment and authentication paths.
