# Financial metric definitions (personal and administrator reports)

These come from the same views and rules as `financial-rules.md`.

| Metric | Definition |
| --- | --- |
| Recorded balance | `wallet_balances.balance`: the sum of ledger entries for non-archived wallets. A point-in-time value (now). |
| Income | `financial_activity.income`: posted INCOME, minus refunds of income |
| Expenses | `financial_activity.expense`: posted EXPENSE and FEE, minus refunds of expenses |
| Transfers, opening balances, adjustments | Neither income nor expense. They move or set balances only. |
| Net cash flow | Income − Expenses |
| Savings allocations | Sum of `saving_contributions.signed_amount` in the period, in the goal's currency. An allocation earmarks money in a wallet; it's not an expense. |
| Transactions | Posted transactions excluding OPENING and ADJUSTMENT |
| Average transaction | Mean amount of INCOME, EXPENSE and FEE transactions |
| Users recording activity | Distinct users with any posted transaction in the period |

**Currencies:** USD and KHR are always reported separately and never added together. Rankings compare one currency at a time.

**Dates:** transaction dates are the user's recorded dates. Registration and activity days use the reporting zone `Asia/Phnom_Penh` (`FINORA_ADMIN_REPORTING_TIMEZONE`). Ranges are inclusive and default to the current month.

**Scope:** platform analytics count USER accounts that are ACTIVE or SUSPENDED by default. DELETED accounts are included only on request, and the administrator is never counted.

These are user-recorded values, not verified bank balances, wealth, or Finora revenue.
