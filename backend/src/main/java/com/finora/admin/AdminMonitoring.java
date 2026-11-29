package com.finora.admin;

import static com.finora.admin.AdminSupport.*;

import com.finora.common.Db;
import com.finora.common.JobStatus;
import com.finora.telegram.TelegramProperties;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Activity logs, Telegram integration statistics and sanitized system health. Never returns
 * secrets, tokens, credentials, stack traces, message bodies or environment values.
 */
@RestController
@RequestMapping("/api/v1/admin")
@Transactional(readOnly = true)
public class AdminMonitoring {
  private final Db db;
  private final AdminSupport support;
  private final TelegramProperties telegram;
  private final String version, commit;

  public AdminMonitoring(
      Db db, AdminSupport support, TelegramProperties telegram,
      @Value("${RENDER_GIT_COMMIT:}") String commit) {
    this.db = db;
    this.support = support;
    this.telegram = telegram;
    this.commit = commit.length() > 7 ? commit.substring(0, 7) : commit;
    String v = AdminMonitoring.class.getPackage().getImplementationVersion();
    this.version = v == null ? "1.8.0" : v;
  }

  // ------------------------------------------------------------------ audit logs

  @GetMapping("/audit-logs")
  @PreAuthorize("hasAuthority('ADMIN_AUDIT_VIEW')")
  public Map<String, Object> auditLogs(@RequestParam Map<String, String> q) {
    int page = AdminSupport.page(q.get("page")), size = support.pageSize(q.get("size"));
    var where = new StringBuilder(" where 1=1");
    var args = new LinkedHashMap<String, Object>();
    String search = q.getOrDefault("q", "").strip();
    if (!search.isEmpty()) {
      where.append(" and (l.action ilike :q or u.username ilike :q or l.reason ilike :q)");
      args.put("q", "%" + search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
    }
    if (!q.getOrDefault("action", "").isBlank()) {
      where.append(" and l.action=:action");
      args.put("action", q.get("action").toUpperCase(Locale.ROOT));
    }
    if (!q.getOrDefault("result", "").isBlank()) {
      where.append(" and l.result=:result");
      args.put("result", q.get("result").toUpperCase(Locale.ROOT));
    }
    if (!q.getOrDefault("target", "").isBlank()) {
      where.append(" and l.target_user_id=:target");
      args.put("target", UUID.fromString(q.get("target")));
    }
    if (!q.getOrDefault("from", "").isBlank() || !q.getOrDefault("to", "").isBlank()) {
      var r = support.range(q);
      where.append(" and (l.created_at at time zone '").append(support.tz()).append("')::date between :f and :t");
      args.put("f", r[0]);
      args.put("t", r[1]);
    }
    String from = " from admin_audit_logs l left join users u on u.id=l.target_user_id left join users a on a.id=l.actor_user_id";
    long total = ((Number) db.jdbc.sql("select count(*) n" + from + where).params(args).query().singleRow().get("n")).longValue();
    args.put("limit", size);
    args.put("offset", (long) page * size);
    var rows = db.jdbc.sql(
            "select l.id,l.action,l.module,l.result,l.reason,l.created_at,l.request_id,u.username target_username,l.target_user_id,a.username actor_username"
                + from + where + " order by l.created_at desc limit :limit offset :offset")
        .params(args)
        .query()
        .listOfRows();
    rows.forEach(r -> r.put("created_at", iso(r.get("created_at"))));
    return AdminSupport.page(rows, page, size, total);
  }

  @GetMapping("/audit-logs/{id}")
  @PreAuthorize("hasAuthority('ADMIN_AUDIT_VIEW')")
  public Map<String, Object> auditLog(@PathVariable UUID id) {
    var rows = db.rows(
        """
        select l.*,u.username target_username,a.username actor_username,l.before_value::text before_json,l.after_value::text after_json
        from admin_audit_logs l left join users u on u.id=l.target_user_id left join users a on a.id=l.actor_user_id where l.id=:id
        """,
        "id", id);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    var r = rows.getFirst();
    r.remove("before_value");
    r.remove("after_value");
    r.put("created_at", iso(r.get("created_at")));
    return r;
  }

  // ------------------------------------------------------------------ Telegram

  public Map<String, Object> telegramSummary() {
    var m = new LinkedHashMap<String, Object>();
    m.put("enabled", telegram.enabled);
    m.put("configured", telegram.ready());
    m.put("mode", telegram.polling() ? "polling" : "webhook");
    m.put("webhook_configured", !telegram.polling() && !telegram.webhookUrl.isBlank());
    var last = db.row("select max(processed_at) at,count(*) filter (where processing_status='FAILED') failed from telegram_updates");
    m.put("last_update_processed", iso(last.get("at")));
    m.put("failed_updates", last.get("failed"));
    return m;
  }

  @GetMapping("/telegram/statistics")
  @PreAuthorize("hasAuthority('TELEGRAM_STATISTICS_VIEW')")
  public Map<String, Object> telegramStatistics() {
    var users = db.row(
        """
        select count(*) users,count(*) filter (where exists (select 1 from telegram_accounts a where a.user_id=u.id and a.status<>'DISCONNECTED')) connected
        from users u join user_roles ur on ur.user_id=u.id and ur.role_id=1 where u.status<>'DELETED'
        """);
    long total = ((Number) users.get("users")).longValue(), connected = ((Number) users.get("connected")).longValue();
    var outbox = db.row(
        """
        select count(*) filter (where delivery_status='SENT') sent,count(*) filter (where delivery_status='FAILED') failed,
          count(*) filter (where delivery_status='PENDING') pending from telegram_outbox
        """);
    var out = new LinkedHashMap<String, Object>(telegramSummary());
    out.put("connected_users", connected);
    out.put("adoption_percentage", total == 0 ? 0 : Math.round(connected * 1000.0 / total) / 10.0);
    out.putAll(outbox);
    out.put("recent_errors", db.rows(
        "select sanitized_error error,max(updated_at) last_seen,count(*) times from telegram_outbox where sanitized_error is not null group by 1 order by 2 desc limit 10"));
    ((List<?>) out.get("recent_errors")).forEach(e -> ((Map<String, Object>) e).put("last_seen", iso(((Map<?, ?>) e).get("last_seen"))));
    return out;
  }

  @GetMapping("/telegram/health")
  @PreAuthorize("hasAuthority('TELEGRAM_STATISTICS_VIEW')")
  public Map<String, Object> telegramHealth() {
    return telegramSummary();
  }

  /** Delivery metadata only: never message text, chat ids or codes. */
  @GetMapping("/telegram/delivery-history")
  @PreAuthorize("hasAuthority('TELEGRAM_STATISTICS_VIEW')")
  public List<Map<String, Object>> deliveryHistory() {
    var rows = db.rows(
        "select notification_type type,delivery_status status,retry_count retries,sanitized_error error,created_at,sent_at from telegram_outbox order by created_at desc limit 50");
    rows.forEach(r -> {
      r.put("created_at", iso(r.get("created_at")));
      r.put("sent_at", iso(r.get("sent_at")));
    });
    return rows;
  }

  // ------------------------------------------------------------------ system

  public Map<String, Object> healthSummary() {
    var m = new LinkedHashMap<String, Object>();
    long t0 = System.nanoTime();
    boolean db_ok;
    try {
      db.row("select 1 ok");
      db_ok = true;
    } catch (RuntimeException e) {
      db_ok = false;
    }
    m.put("status", db_ok ? "UP" : "DEGRADED");
    m.put("database", db_ok ? "UP" : "DOWN");
    m.put("database_latency_ms", Math.round((System.nanoTime() - t0) / 1_000_000.0));
    m.put("telegram", telegram.ready() ? "CONFIGURED" : "NOT_CONFIGURED");
    m.put("uptime", uptime());
    return m;
  }

  private static String uptime() {
    var d = Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime());
    return d.toDays() + "d " + d.toHoursPart() + "h " + d.toMinutesPart() + "m";
  }

  @GetMapping("/system/health")
  @PreAuthorize("hasAuthority('SYSTEM_HEALTH_VIEW')")
  public Map<String, Object> health() {
    var m = new LinkedHashMap<String, Object>(healthSummary());
    m.put("recent_errors", JobStatus.errors());
    return m;
  }

  @GetMapping("/system/information")
  @PreAuthorize("hasAuthority('SYSTEM_HEALTH_VIEW')")
  public Map<String, Object> information() {
    var m = new LinkedHashMap<String, Object>();
    m.put("application", "Finora");
    m.put("version", version);
    m.put("commit", commit.isBlank() ? null : commit);
    m.put("java", Runtime.version().feature());
    m.put("uptime", uptime());
    m.put("reporting_timezone", support.tz());
    m.put("migration_version", db.rows("select version from flyway_schema_history where success order by installed_rank desc limit 1")
        .stream().findFirst().map(r -> r.get("version")).orElse(null));
    return m;
  }

  @GetMapping("/system/jobs")
  @PreAuthorize("hasAuthority('SYSTEM_HEALTH_VIEW')")
  public List<Map<String, Object>> jobs() {
    var out = new ArrayList<Map<String, Object>>();
    for (var r : JobStatus.runs()) {
      var m = new LinkedHashMap<String, Object>();
      m.put("job", r.job());
      m.put("last_success", r.lastSuccess() == null ? null : r.lastSuccess().toString());
      m.put("last_failure", r.lastFailure() == null ? null : r.lastFailure().toString());
      m.put("last_error", r.lastError());
      out.add(m);
    }
    return out;
  }
}
