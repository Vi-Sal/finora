# Financial Health scoring model

`FINANCIAL_HEALTH_V1` uses decimal arithmetic. The weights are savings 25%, spending 20%, emergency 20%, cash flow 15%, debt 10% and consistency 10%. Missing components contribute neither points nor weight to the normalized score. The full model has 100 points of possible coverage. Total score is rounded half-up to an integer. Levels begin at 90, 75, 60 and 40.

| Component | Evidence and thresholds |
| --- | --- |
| Savings | Net eligible income and expenses over 90 local days. Rate thresholds descending from 30%, 25%, 20%, 15%, 10%, 5%, and 0% award 100, 90, 80, 65, 50, 30, and 15 respectively. Negative rates earn 0. |
| Spending | Latest completed, nonoverlapping budget period. An overall budget supersedes category budgets for that period. Distinct categories with the same reporting denomination are weighted by planned amounts. Utilization through 90%, 100%, 110%, and 125% earns 100, 85, 65, and 40. Higher utilization earns 10. |
| Emergency | Designated active liquid wallets contribute unreserved funds, and designated goal allocations contribute reserved funds held in eligible wallets. Monthly essentials are normalized to 30 days from at least 30 observed days. Coverage of 6, 4, 3, 2, and 1 months earns 100, 90, 80, 65, and 45. Positive coverage below one month earns 20. Confirmed zero earns 0 when essential spending is known. |
| Cash flow | Obligation coverage 50%, completed-month stability 30%, historical income consistency 20%. Normalize when at least half the internal weight has evidence. Obligation coverage thresholds of 1.5, 1, 0.75, 0.5, and below 0.5 earn 100, 80, 60, 40, and 10. Pending overdue bills remain obligations. |
| Debt | Confirmed no debt earns 100. Declared repayment ratios through 10%, 20%, 30%, and 40% earn 90, 80, 60, and 40. Higher ratios earn 15. Unknown or deferred payments remain unavailable. |
| Consistency | Review frequency and record completeness carry 30% each. Review of obligations and saving plans carries 20% each. Counts and confirmations summarize review habits. |

Publishing requires at least 60% coverage, seven observed calendar days, and convertible income and expense evidence. Seven to 29 days is preliminary. High confidence also requires 90 observed days, 80% coverage and three completeness reviews. Record age measures span rather than transactional frequency.

Posted activity follows the ledger’s refund, fee and exclusion rules. Historical amount conversions use transaction FX snapshots. Current reserves, obligations and debt use the user’s rate effective on calculation day. A missing required rate suppresses the affected input.

Historical change requires the same version, reporting currency, known component set and coverage, and two available scores. A score is a personal wellness indicator and has no role in lending or account eligibility.
