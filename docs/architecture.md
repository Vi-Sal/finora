# Architecture and financial definitions

Finora is a Java 21 modular monolith. Spring MVC serves the versioned API and compiled Vite assets. An explicit allowlist forwards frontend routes to the SPA. Static asset misses, unrecognized APIs, Actuator and the OAuth callback follow their own handlers. The Vite development server proxies API and OAuth routes to the backend.

## Authentication and privacy

Users sign up with full name, username and email. Finora emails a 10-character one-time password (BCrypt-hashed, valid 24 hours); signing in with it forces a password change before any non-auth API answers (`PasswordChangeGate`). Five failed attempts lock the account for 15 minutes. Password reset emails a 30-minute one-time password and leaves the current password working. Google OIDC is optional and, when enabled, ends in the same token issuance.

Authentication is stateless. After sign-in the server sets two HttpOnly cookies: `FINORA_ACCESS`, an HS256 JWT valid for 15 minutes, and `FINORA_REFRESH`, a JWT scoped to `/api/v1/auth` with SameSite=Strict, lasting 30 days with "keep me signed in" or the browser session (12-hour server limit) otherwise. Both name a row in `auth_sessions`; every request checks that row, so logout, sign-out-everywhere, a password change or a sign-in on another device revokes access at once. Only one device session per user is active. The refresh token's SHA-256 hash is stored and rotated on each use; presenting a rotated token outside a 60-second race window revokes all sessions of the user. Tokens never reach JavaScript or response bodies. CSRF protection uses an HttpOnly cookie token that the SPA reads from `GET /api/v1/auth/csrf` and echoes in a header. Finance responses are `no-store`; the service worker caches public shell assets only. Privacy mode masks amounts and suppresses chart data.

Login, sign-up, reset and refresh are rate limited per client address. Actuator exposes health only and interactive API documentation requires sign-in.

## Ledger and concurrency

Each movement has one transaction header and one or more signed entries. Money uses PostgreSQL NUMERIC(19,4) and Java BigDecimal. Rates use NUMERIC(19,8). JSON serializes monetary decimals as strings. The browser formats strings for display and converts values to numbers for chart geometry.

- Income credits a wallet. An expense debits it. Opening balances and reconciliation deltas appear as their own movement types.
- A transfer debits the source and credits the destination atomically. A fee has its own linked expense record. Cross-currency transfers store the credited amount and agreed destination-currency units per source unit.
- A linked refund uses the original wallet and category, moves funds in the opposite direction and reduces the original income or expense metric. Cumulative refunds cannot exceed the original posted amount.
- A reversal appends offsetting entries and marks the header reversed. Editing reverses the old version and creates a replacement in one database transaction. Linked fees reverse with their transfer. Receipts and occurrence references follow the replacement.
- Wallet balances derive from signed entries, including offsets. A per-owner row lock serializes writes affecting money, reservations, and scheduler posting. The policy prohibits spending below the total currently earmarked in each wallet and prohibits negative current balances. Backdated movements restate historical activity.
- Saving allocations reserve existing same-currency wallet funds. Withdrawals release only the funds allocated from the chosen wallet. Completed goals continue to reserve funds until withdrawal. The Transfer & reserve operation combines a real transfer with a reservation of the credited amount in one database transaction. A failed allocation rolls back both movements.
- Posting retries use a unique per-user UUID idempotency key, request fingerprint and original result. Reusing a key for different content is rejected.

## Financial metrics

| Metric | Definition |
| --- | --- |
| Income and expenses | Posted activity within inclusive financial dates, net of linked refunds. Transfer fees count as expenses. |
| Net cash flow | Income less expenses. |
| Net savings rate | 100 × net cash flow / income. |
| Allocation rate | 100 × net saving contributions / income. |
| Net contributions | Sum of signed saving allocations and withdrawals during the period. |
| Liquid balance | Sum of included, active liquid wallet balances valued at the current effective rate. |
| Unallocated balance | Liquid balance less the reservations held in those eligible wallets. |
| Budget usage | Eligible posted spending during the budget’s dates and scope / limit × 100. Overlapping category and overall limits are presented individually. Dashboard overall remaining requires a single applicable overall budget. |
| Goal progress | Allocated funds / target × 100. |
| Safe to spend | Eligible unallocated cash less pending due expenses through period end, unfunded period saving commitments and the safety buffer. Expected income is excluded. The estimate is floored at zero. |
| Daily allowance | Safe-to-spend estimate divided by remaining period days, with at least one day in the denominator. |
| Period change | Relative change against the preceding comparable period. A zero or unavailable denominator yields an unavailable comparison. |
| Daily average expense | Net period expense divided by calendar days in the selected range. |

A planned goal commitment is capped at the amount remaining and reduced by net contributions already made during the selected period. A selected-wallet estimate includes planned goals explicitly linked to that wallet. Finora reserves pending expense occurrences, including overdue items. The scheduler materializes up to one year ahead. If a rule still has unmaterialized expense dates inside the requested horizon, the estimate is unavailable. Historical dashboard filters change activity measures while the available-cash estimate uses current holdings.

## Currency and dates

The configured rate always means **KHR per USD**. Transactions snapshot the rate applicable on their original financial date. A later rate change affects current valuation and subsequent postings. Reports propagate a missing conversion as unavailable. A native-currency total requires no rate. A historical posting made without a required snapshot stays unavailable in cross-currency reports. UI display rounds USD to cents and KHR to whole riel. Stored precision is retained.

Timestamps use PostgreSQL timestamptz. An entered financial date is a local calendar date in the profile timezone, initially Asia/Phnom_Penh. A monthly schedule anchored on the 31st uses February’s last day and returns to the 31st where available. Rule/date uniqueness and occurrence-based posting keys make scheduler catch-up repeatable.

## Future Flutter integration

Flutter can consume the versioned REST routes and decimal-string DTOs and share validation, reporting and ledger behavior. Use authenticated OpenAPI as the contract starting point. Design native Google authorization-code/PKCE, token issuance, refresh, revocation and secure device storage before enabling a mobile client. Keep the web session and CSRF lifecycle for the browser.

