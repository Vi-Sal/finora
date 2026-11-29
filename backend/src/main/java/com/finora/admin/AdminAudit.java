package com.finora.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finora.common.Db;
import com.finora.security.FinoraPrincipal;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Append-only administrator audit trail ({@code admin_audit_logs}; a database trigger refuses
 * updates and deletes). Values must already be sanitized: never passwords, hashes, codes, tokens,
 * session ids, full phone numbers or raw financial records. Successful actions are written in the
 * caller's transaction; failures and denials in their own, so they survive a rollback.
 */
@Service
public class AdminAudit {
  private final Db db;
  private final ObjectMapper json;
  private final TransactionTemplate separate;

  public AdminAudit(Db db, ObjectMapper json, PlatformTransactionManager tm) {
    this.db = db;
    this.json = json;
    this.separate = new TransactionTemplate(tm);
    separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  public record Entry(
      UUID actor, UUID target, String action, String module, String resourceType, Object resourceId,
      String reason, Map<String, ?> before, Map<String, ?> after, String result) {}

  public void success(String action, String module, UUID target, String reason, Map<String, ?> before, Map<String, ?> after) {
    var e = new Entry(actor(), target, action, module, target == null ? null : "USER", target, reason, before, after, "SUCCESS");
    // Read-only queries (financial analytics) record their access in a separate, writable transaction.
    if (org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly())
      separate.executeWithoutResult(s -> write(e));
    else write(e);
  }

  public void failure(String action, String module, UUID actor, UUID target, String result) {
    separate.executeWithoutResult(s -> write(new Entry(actor, target, action, module, null, null, null, null, null, result)));
  }

  public void write(Entry e) {
    db.run(
        """
        insert into admin_audit_logs(actor_user_id,target_user_id,action,module,resource_type,resource_id,reason,
          before_value,after_value,result,request_id)
        values(:a,:t,:act,:m,:rt,:rid,:reason,cast(:b as jsonb),cast(:af as jsonb),:res,:req)
        """,
        "a", e.actor(), "t", e.target(), "act", e.action(), "m", e.module(), "rt", e.resourceType(),
        "rid", e.resourceId() == null ? null : String.valueOf(e.resourceId()),
        "reason", e.reason() == null ? null : e.reason().length() > 300 ? e.reason().substring(0, 300) : e.reason(),
        "b", toJson(e.before()), "af", toJson(e.after()), "res", e.result(), "req", requestId());
  }

  private String toJson(Map<String, ?> m) {
    if (m == null) return null;
    try {
      return json.writeValueAsString(m);
    } catch (Exception ex) {
      return null;
    }
  }

  static UUID actor() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null && auth.getPrincipal() instanceof FinoraPrincipal p ? p.id() : null;
  }

  /** Correlates entries written by one request (X-Request-Id when supplied, else random). */
  static String requestId() {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a) {
      var req = a.getRequest();
      Object id = req.getAttribute("finora.request-id");
      if (id == null) {
        String header = req.getHeader("X-Request-Id");
        id = header != null && header.matches("[A-Za-z0-9-]{8,64}") ? header : UUID.randomUUID().toString();
        req.setAttribute("finora.request-id", id);
      }
      return id.toString();
    }
    return null;
  }
}
