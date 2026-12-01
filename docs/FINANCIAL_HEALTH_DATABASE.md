# Financial Health database

V11 seeds two menus and separate permissions for USER and ADMIN. It adds nine tables. Settings control emergency funding, debt and reminders. Three owner-qualified association tables reference existing wallets, goals and expense categories. Reviews are keyed by user and date. Calculation state holds the current JSON assessment and due time. Historical observations key on user, date and kind with a policy identifier and summary columns. Recommendation dismissals and milestones each use an owner and a stable code. Historical JSON stores metrics and configuration assumptions in use for the assessment.

V11 is incremental. V1 through V10 remain the applied baseline. V11 does not rewrite ledger data. Production migration requires owner approval and a verified backup. Use the existing Flyway startup flow in the intended environment.
