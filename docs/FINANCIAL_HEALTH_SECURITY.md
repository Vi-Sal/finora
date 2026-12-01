# Financial Health security

Personal handlers use the existing USER filter, explicit permissions and current principal. Association edits validate ownership and eligibility within the same transaction. Reports query the signed-in owner, set no-store and have a per-owner rate limit. Manual recalculation is also rate limited. Simulations do not write ledger records or snapshots.

Administrator endpoints use ADMIN authorization, an aggregate permission and read-only transactions. Score aggregates group by version, currency and date. Small cohorts and incomplete distributions are suppressed. Adoption suppresses both totals when counts could expose a group below the configured threshold.

The Telegram entry points inherit linked private chat checks and require the summaries permission. Reminder delivery requires the reports permission and opt-in. Reminder messages contain no amounts or scores.
