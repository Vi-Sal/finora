# Finora 1.9 release report

Finora’s existing React, Spring Boot, PostgreSQL and Telegram stack now has a Financial Health module. V11 adds the feature’s tables and grants appropriate roles their database-driven menu entries. The feature uses the same deterministic V1 policy for personal assessments, simulation and bot interactions. The repository review identified that some older handover entries describe superseded sign-in methods and migration numbers. Finora 1.8’s executable configuration and V1–V10 migrations define the baseline for this upgrade.

| Area | Status | Scope |
| --- | --- | --- |
| Score and confidence | COMPLETE | Weighted six-indicator calculation, levels, evidence requirements, confidence, normalization, currency treatment and comparable observations. |
| Personal web experience | COMPLETE | Dynamic navigation, dashboard widget, detail cards, read-only scenario forms, privacy mode, history, settings and an insufficient-data guide. |
| Emergency and debt | PARTIAL | Emergency designations, essentials, contribution planning and coverage estimates. Optional debt status and repayment are supported. Outstanding debt metadata is pending. |
| Recommendations and achievements | PARTIAL | Rule-based tips and dismissals, comparable 10-point improvement, score, review and emergency milestones. Estimated recommendation gains, selected savings-target awards and richer achievement progress are pending. |
| Observations and lifecycle | PARTIAL | Owner-locked recalculation, after-commit invalidation, due queue and immutable daily and month-end observations. Quarterly and annual rollups and historical reconstruction are pending. Month-end gaps remain visible. |
| Simulation | PARTIAL | Web scenarios for income, expenses, savings, essentials, emergency contributions, debt and purchases. Budget adherence and historical income variation remain fixed in the scenario. Telegram supports income, expense, emergency savings, debt and purchase scenarios. |
| Telegram | PARTIAL | Existing private bot menu, score and breakdown, history, tips, achievements, fund coverage, report links, scenario conversations and preference controls. Some score labels and recommendations remain in English. Direct PDF delivery, milestone alerts are pending. |
| Reminders | PARTIAL | Opt-in weekly and monthly reminders use existing quiet hours, permission checks and outbox deduplication. No live provider delivery was performed. |
| Monthly PDF | PARTIAL | Owner-scoped PDF of a finalized assessment with component scores, eligible cash flow and emergency coverage. Narrative recommendations, charts, Khmer rendering and full monthly financial statements are pending. |
| Administrator analytics | PARTIAL | Aggregate month and currency trends, median/average, minimum cohort suppression, level buckets and basic assessment adoption. Component dashboards and channel usage telemetry are pending. |
| Production migration and rollout | UNVERIFIED | Requires explicit approval and release verification on the intended environment. |

## Integration and operation

The implementation reuses the posted ledger aggregates, wallet balances, budget periods, savings allocations, recurring obligations, permission and menu tables, financial change events, and private Telegram inbox and outbox. The policy, storage, API, scheduling and PDF classes live in the `financialhealth` package. Frontend screens and display styles live under `features/financial-health`, with hooks into the personal dashboard and both existing shells.

See the [API inventory](FINANCIAL_HEALTH_API.md), [scoring model](FINANCIAL_HEALTH_SCORING_MODEL.md), [migration and permissions](FINANCIAL_HEALTH_DATABASE.md), [Telegram reference](FINANCIAL_HEALTH_TELEGRAM.md), [security notes](FINANCIAL_HEALTH_SECURITY.md) and [deployment environment](FINANCIAL_HEALTH_DEPLOYMENT.md). The same Docker image and Render service are the deployment target. The main optional settings control the scheduler and minimum aggregate cohort.

## Browser captures

The [desktop](financial-health-desktop.png) and [mobile](financial-health-mobile.png) screenshots show a newly onboarded account against disposable PostgreSQL. Financial Health correctly reports insufficient data in that workspace.

## Verification

- Backend compilation and executable JAR build passed. The backend suite passed 67 tests with zero failures or skips. PostgreSQL Testcontainers applied V11 against fresh disposable databases.
- The strict TypeScript and Vite build passed. Vitest passed all 13 tests.
- All seven Playwright scenarios passed in Chrome. The Financial Health scenario ran against the real application and a disposable PostgreSQL database. It checked the dashboard entry, insufficient-data state, mobile overflow, simulator and reports empty state.
- The existing Telegram startup-alert regression had depended on the unredacted contents of an asynchronous outbox row. The test now asserts the captured delivery after installing its mock.
