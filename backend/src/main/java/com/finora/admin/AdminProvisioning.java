package com.finora.admin;

import com.finora.common.Db;
import com.finora.security.Tokens;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Controlled, one-time administrator provisioning (Finora 1.8). Off by default. When
 * FINORA_ADMIN_BOOTSTRAP_ENABLED=true and FINORA_ADMIN_BOOTSTRAP_USER_ID names an existing account
 * by its immutable UUID (never by username), the account is promoted at startup only if: it is
 * ACTIVE with a native password, has finished any account upgrade, has a verified Telegram link,
 * and no administrator exists. An account with personal financial records is refused unless
 * FINORA_ADMIN_BOOTSTRAP_ALLOW_FINANCIAL_DATA=true (records are kept but hidden while the account is
 * the administrator; prefer a dedicated account). The database's single-admin index rejects any
 * concurrent second promotion. There is no API for this. Disable the flag after it succeeds.
 */
@Component
public class AdminProvisioning {
  private static final Logger log = LoggerFactory.getLogger(AdminProvisioning.class);
  private final Db db;
  private final TransactionTemplate tx;
  private final Tokens tokens;
  private final boolean enabled, allowFinancial, adminEnabled;
  private final String userId;

  public AdminProvisioning(
      Db db, TransactionTemplate tx, Tokens tokens,
      @Value("${FINORA_ADMIN_ENABLED:true}") boolean adminEnabled,
      @Value("${FINORA_ADMIN_BOOTSTRAP_ENABLED:false}") boolean enabled,
      @Value("${FINORA_ADMIN_BOOTSTRAP_USER_ID:}") String userId,
      @Value("${FINORA_ADMIN_BOOTSTRAP_ALLOW_FINANCIAL_DATA:false}") boolean allowFinancial) {
    this.db = db;
    this.tx = tx;
    this.tokens = tokens;
    this.adminEnabled = adminEnabled;
    this.enabled = enabled;
    this.userId = userId.strip();
    this.allowFinancial = allowFinancial;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void bootstrap() {
    if (!enabled) return;
    String outcome;
    try {
      outcome = provision(UUID.fromString(userId));
    } catch (IllegalArgumentException e) {
      outcome = "FINORA_ADMIN_BOOTSTRAP_USER_ID is not a valid UUID";
    }
    log.warn("Administrator bootstrap: {}. Set FINORA_ADMIN_BOOTSTRAP_ENABLED=false now.", outcome);
  }

  /** Returns a sanitized outcome; promotes only when every check passes. */
  public String provision(UUID user) {
    if (!adminEnabled) return "administration is disabled (FINORA_ADMIN_ENABLED=false)";
    return tx.execute(s -> {
      var rows = db.rows(
          """
          select u.status,u.password_hash is not null has_password,u.auth_migration_required,ur.role_id,
            exists (select 1 from telegram_accounts a where a.user_id=u.id and a.status='CONNECTED' and a.verified_at is not null)
              or u.admin_telegram_chat_id is not null telegram,
            exists (select 1 from transactions t where t.user_id=u.id) or exists (select 1 from wallets w where w.user_id=u.id) financial
          from users u join user_roles ur on ur.user_id=u.id where u.id=:u for update of u
          """,
          "u", user);
      if (rows.isEmpty()) return "account not found";
      var r = rows.getFirst();
      if (((Number) r.get("role_id")).intValue() == 2) return "this account is already the administrator";
      if (!db.rows("select 1 from user_roles where role_id=2").isEmpty()) return "another administrator already exists (replacement needs a maintenance procedure)";
      if (!"ACTIVE".equals(r.get("status"))) return "account is not ACTIVE";
      if (!Boolean.TRUE.equals(r.get("has_password")) || Boolean.TRUE.equals(r.get("auth_migration_required")))
        return "account has no native password yet (finish registration or the account upgrade first)";
      if (!Boolean.TRUE.equals(r.get("telegram")))
        return "account has no verified Telegram link or administrator code chat (needed for sign-in codes)";
      if (Boolean.TRUE.equals(r.get("financial")) && !allowFinancial)
        return "account has personal financial records; use a dedicated administrator account, or set "
            + "FINORA_ADMIN_BOOTSTRAP_ALLOW_FINANCIAL_DATA=true to keep the records (hidden while it is the administrator)";
      db.run("update user_roles set role_id=2,assigned_at=now(),assigned_by=null where user_id=:u", "u", user);
      // Existing sessions predate the role and the Telegram-code sign-in: end them.
      tokens.revokeAll(user, null, "ADMIN_PROVISIONED");
      db.run(
          "insert into admin_audit_logs(actor_user_id,target_user_id,action,module,resource_type,resource_id,reason,after_value,result) values(null,:u,'ADMIN_PROVISIONED','SECURITY','USER',:r,'Controlled bootstrap',cast(:a as jsonb),'SUCCESS')",
          "u", user, "r", user.toString(), "a", "{\"role\":\"ADMIN\"}");
      return "account promoted to ADMIN";
    });
  }

  /** For tests and diagnostics: the current administrator, if any. */
  public Map<String, Object> current() {
    return db.rows("select user_id from user_roles where role_id=2").stream().findFirst().orElse(Map.of());
  }
}
