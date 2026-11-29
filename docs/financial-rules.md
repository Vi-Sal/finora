# Financial rules

These rules are implemented in the backend (`transaction/Ledger.java`, `dashboard/Reports.java`, `saving/Savings.java`, `budget/Budgets.java`, migration views). The browser only formats results.

## Money and currency

- Java `BigDecimal` and PostgreSQL `NUMERIC(19,4)`; exchange rates `NUMERIC(19,8)`. No float or double in business logic. JSON carries decimals as strings.
- Currencies are USD and KHR. A configured rate always means **KHR per USD**.
- Every transaction stores `historical_rate`, the rate effective on its financial date. Reports convert with that snapshot. Later rate edits or deletions never rewrite history.
- A missing required conversion makes the affected total `null` ("Unavailable"). USD and KHR are never summed without a rate.
- Display rounds USD to cents and KHR to whole riel; stored precision is kept.
- Financial dates are local dates in the profile timezone (default `Asia/Phnom_Penh`).

## Ledger

Each movement is one `transactions` header with signed `transaction_entries`. A wallet balance is the sum of its entries.

| Movement | Effect | Income/expense? |
| --- | --- | --- |
| Income | Credits the wallet | Income |
| Expense | Debits the wallet | Expense |
| Transfer | Debits source, credits destination atomically | Neither |
| Transfer fee | Separate linked `FEE` record debiting the source | Expense |
| Opening balance | Credits the wallet | Neither |
| Adjustment / reconciliation | Signed delta to match the real balance | Neither |
| Refund | Reverses part or all of a linked income or expense in the original wallet and category; cumulative refunds ≤ original | Reduces the original metric |
| Delete | Permanently removes the header, its entries, tags, receipts and linked fees in one database transaction; refused if it would leave a wallet negative or below its goal reservations, or while refunds still reference it. A settled recurring occurrence becomes payable again (skipped for auto-post rules). The removed version is kept as a JSON snapshot in `audit_logs.details` | Removed from metrics |
| Edit | Rewrites the same record in place (same id): entries, fee and rate snapshot are recalculated in one database transaction; the previous version is kept as a JSON snapshot in `audit_logs.details` | Recalculated |

Writes take a per-user row lock. Retries with the same `Idempotency-Key` return the original result; reusing a key for different content is rejected. A wallet may not go below zero or below the amount reserved in it for goals.

## Saving allocations

A contribution earmarks existing funds in a same-currency wallet; it moves no money. Allocations do not reduce the balance or net worth and are not expenses. Withdrawals release only what was reserved from that wallet. "Transfer & reserve" posts a real transfer and reserves the credited amount in one database transaction.

## Metrics

| Metric | Definition |
| --- | --- |
| Income | Posted income in the period, net of linked refunds |
| Expenses | Posted expenses and transfer fees in the period, net of linked refunds |
| Net cash flow | Income − expenses |
| Net saving rate | Net cash flow ÷ income × 100; unavailable when income is zero |
| Saving allocation rate | Net saving contributions ÷ income × 100; unavailable when income is zero |
| Total liquid balance | Active wallets marked liquid, converted at the current rate |
| Available unallocated | Liquid balance − reservations held in those wallets |
| Budget usage | Eligible posted expenses in the budget dates and scope ÷ limit × 100 |
| Period change | (current − previous) ÷ |previous| × 100 against the preceding comparable period; unavailable when the previous value is zero or unavailable |

## Safe to spend

```
safe_to_spend = max(0,
    liquid balance
  − existing saving reservations
  − pending expense occurrences due by period end (including overdue)
  − remaining planned goal contributions for the period not already made
  − safety buffer)
daily allowance = safe_to_spend ÷ remaining days in the period (minimum 1)
```

Expected income is never counted as cash. Planned goal contributions are capped at the amount still needed and reduced by contributions already made in the period, so funds already reserved are not subtracted twice. If a recurring expense has dates inside the period that have not yet been materialised, the estimate is reported as unavailable instead of being understated.

## Recurring transactions

Occurrences are materialised up to one year ahead with a unique `(rule, date)` key. A pending occurrence is a plan, not a transaction. Confirming it posts a transaction using the occurrence ID as the idempotency key, so scheduler retries and restarts cannot double-post. Automatic posting is opt-in per rule; postings that would overdraw a wallet stay pending.

## Insights

Insights are deterministic and fire only when every value they use is available: spending up or down by at least 10% against the previous period, net saving rate up by at least 1 percentage point, the largest expense category and its share, budgets at or above their alert threshold, goals whose plan cannot meet the required monthly amount (or whose date has passed), and pending bills compared with unallocated cash.
