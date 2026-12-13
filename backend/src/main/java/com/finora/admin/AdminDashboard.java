package com.finora.admin;

import static com.finora.admin.AdminSupport.*;

import com.finora.common.Db;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Administrator dashboard: real platform statistics (USER accounts only), read-only. */
@RestController
@RequestMapping("/api/v1/admin/dashboard")
@Transactional(readOnly = true)
public class AdminDashboard {
  private final Db db;
  private final AdminSupport support;
  private final AdminFinance finance;
  private final AdminCache cache;
  private final AdminMonitoring monitoring;

  public AdminDashboard(Db db, AdminSupport support, AdminFinance finance, AdminCache cache, AdminMonitoring monitoring) {
    this.db = db;
    this.support = support;
    this.finance = finance;
    this.cache = cache;
    this.monitoring = monitoring;
  }

  @GetMapping
  @PreAuthorize("hasAuthority('ADMIN_DASHBOARD_VIEW')")
  public Map<String, Object> dashboard(@RequestParam Map<String, String> q) {
    var r = support.range(q);
    var statuses = statuses(q);
    return cache.get("dashboard:" + r[0] + r[1] + statuses, () -> {
      var out = new LinkedHashMap<String, Object>();
      out.put("from", r[0].toString());
      out.put("to", r[1].toString());
      out.put("users", users());
      out.put("finance", finance.overview(r[0], r[1], statuses));
      out.put("note", "Financial values are user-recorded per currency (USD and KHR are never combined); balances are current, income and expenses cover the selected period.");
      return out;
    });
  }

  /** Account status (ACTIVE) is different from being recently active (signed in or recorded something). */
  public Map<String, Object> users() {
    var m = new LinkedHashMap<String, Object>(db.row(
        """
        select count(*) total,
          count(*) filter (where u.status='ACTIVE') active,
          count(*) filter (where u.status='SUSPENDED') suspended,
          count(*) filter (where u.status='DELETED') deleted,
          count(*) filter (where (u.created_at at time zone :tz)::date = (now() at time zone :tz)::date) new_today,
          count(*) filter (where u.created_at >= now() - interval '7 days') new_week,
          count(*) filter (where (u.created_at at time zone :tz)::date >= date_trunc('month', now() at time zone :tz)::date) new_month,
          count(*) filter (where u.last_login >= now()-interval '7 days' or exists (select 1 from audit_logs l where l.user_id=u.id and l.created_at>=now()-interval '7 days')) active_7d,
          count(*) filter (where u.last_login >= now()-interval '30 days' or exists (select 1 from audit_logs l where l.user_id=u.id and l.created_at>=now()-interval '30 days')) active_30d,
          count(*) filter (where exists (select 1 from telegram_accounts a where a.user_id=u.id and a.status<>'DISCONNECTED')) telegram_connected,
          count(*) filter (where u.phone_number is not null) with_phone
        from users u join user_roles ur on ur.user_id=u.id and ur.role_id=1
        """,
        "tz", support.tz()));
    long total = ((Number) m.get("total")).longValue();
    long tg = ((Number) m.get("telegram_connected")).longValue();
    m.put("telegram_percentage", total == 0 ? 0 : Math.round(tg * 1000.0 / total) / 10.0);
    return m;
  }

  @GetMapping("/user-growth")
  @PreAuthorize("hasAuthority('ADMIN_DASHBOARD_VIEW')")
  public Map<String, Object> growth(@RequestParam Map<String, String> q) {
    var r = support.range(q);
    return cache.get("dash-growth:" + r[0] + r[1], () -> finance.growth(r[0], r[1]));
  }

  @GetMapping("/financial-trends")
  @PreAuthorize("hasAuthority('ADMIN_DASHBOARD_VIEW')")
  public Map<String, Object> trends(@RequestParam Map<String, String> q) {
    var r = support.range(q);
    String c = currency(q), g = q.getOrDefault("group", "day");
    var statuses = statuses(q);
    return cache.get("dash-trend:" + c + r[0] + r[1] + g + statuses, () -> finance.incomeExpenses(c, r[0], r[1], statuses, g));
  }

  @GetMapping("/recent-activity")
  @PreAuthorize("hasAuthority('ADMIN_DASHBOARD_VIEW')")
  public Map<String, Object> recent() {
    var registrations = db.rows(
        """
        select u.id,u.full_name,u.username,u.status,u.created_at,(select (extract(epoch from av.updated_at)*1000)::bigint from user_avatars av where av.user_id=u.id and u.use_telegram_photo) avatar_version,
          exists (select 1 from telegram_accounts a where a.user_id=u.id and a.status<>'DISCONNECTED') telegram_connected
        from users u join user_roles ur on ur.user_id=u.id and ur.role_id=1 order by u.created_at desc limit 8
        """);
    registrations.forEach(x -> x.put("created_at", iso(x.get("created_at"))));
    var admin = db.rows(
        """
        select l.id,l.action,l.module,l.result,l.created_at,u.username target_username
        from admin_audit_logs l left join users u on u.id=l.target_user_id
        where l.action not in ('USER_LIST_ACCESSED') order by l.created_at desc limit 8
        """);
    admin.forEach(x -> x.put("created_at", iso(x.get("created_at"))));
    return Map.of("registrations", registrations, "admin_activity", admin,
        "telegram", monitoring.telegramSummary(), "system", monitoring.healthSummary());
  }
}
