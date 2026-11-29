package com.finora.common;

import java.util.UUID;

/**
 * Published (via {@link Db#audit}) whenever a user's financial data changes. Live listeners act on
 * it only after the surrounding transaction commits.
 *
 * @param source WEB, TELEGRAM or RECURRING
 */
public record FinanceChanged(UUID user, String action, String source, UUID resourceId) {}
