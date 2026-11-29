# Administrator audit log

`admin_audit_logs` is append-only. A trigger (`admin_audit_no_change`) rejects any UPDATE or DELETE, and there are no foreign keys, so the trail outlives accounts.

**Fields:** actor, target, action, module, resource type and ID, reason, sanitized before and after values, result (SUCCESS, FAILURE or DENIED), request ID (from `X-Request-Id` or random) and time.

**Actions recorded:**
- **Sign-in:** ADMIN_LOGIN_SUCCESS, ADMIN_LOGIN_FAILED, ADMIN_OTP_VERIFIED
- **Viewing:** USER_LIST_ACCESSED, USER_PROFILE_VIEWED
- **Account changes:** USER_PROFILE_UPDATED, USER_SUSPENDED, USER_ACTIVATED, USER_SOFT_DELETED, USER_RESTORED
- **Passwords:** USER_PASSWORD_RESET_REQUESTED, USER_PASSWORD_RESET_COMPLETED
- **Sessions:** USER_SESSION_REVOKED, USER_ALL_SESSIONS_REVOKED
- **Financial access:** USER_FINANCIAL_SUMMARY_VIEWED, FINANCIAL_RANKINGS_VIEWED
- **Other:** ADMIN_PERMISSION_DENIED, ADMIN_SETTINGS_UPDATED, ADMIN_PROVISIONED

**Never stored:** passwords, hashes, codes, tokens, session IDs, full phone numbers or financial records.

**Retention:** entries are kept indefinitely. Archiving needs a database-owner procedure, because the application can't delete them.

The **Activity Logs** page supports search, filters (result and date range), pagination and a detail view.
