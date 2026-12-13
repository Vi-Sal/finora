package com.finora.admin;

import static com.finora.admin.AdminSupport.*;

import com.finora.common.Db;
import com.finora.security.AdminLogin;
import com.finora.security.AuthPolicy;
import com.finora.security.Tokens;
import com.finora.security.Usernames;
import com.finora.telegram.TelegramApi;
import com.finora.telegram.TelegramIdentity;
import java.time.ZoneId;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * User management for the single administrator (Finora 1.8). Only USER accounts are manageable;
 * the administrator never appears here. Nothing in this class can create, change or delete a
 * financial record: deletion is logical (status DELETED) and every financial row stays. Sensitive
 * actions need a reason and a recent Telegram step-up code, and every action is audited.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUsers {
  private static final Map<String, String> SORT =
      Map.of(
          "created_at", "u.created_at",
          "last_login", "u.last_login",
          "username", "lower(u.username)",
          "full_name", "lower(u.full_name)",
          "status", "u.status");

  private final Db db;
  private final AdminSupport support;
  private final AdminAudit audit;
  private final AdminLogin login;
  private final Tokens tokens;
  private final Usernames usernames;
  private final TelegramIdentity telegram;
  private final AuthPolicy policy;
  private final AdminCache cache;

  public AdminUsers(
      Db db, AdminSupport support, AdminAudit audit, AdminLogin login, Tokens tokens, Usernames usernames,
      TelegramIdentity telegram, AuthPolicy policy, AdminCache cache) {
    this.db = db;
    this.support = support;
    this.audit = audit;
    this.login = login;
    this.tokens = tokens;
    this.usernames = usernames;
    this.telegram = telegram;
    this.policy = policy;
    this.cache = cache;
  }

  // ------------------------------------------------------------------ list and statistics

  private static final String LIST_FROM =
      """
       from users u join user_roles ur on ur.user_id=u.id and ur.role_id=1
       left join telegram_accounts a on a.user_id=u.id and a.status<>'DISCONNECTED'
       left join lateral (select max(created_at) at from audit_logs l where l.user_id=u.id) act on true
      """;

  @GetMapping
  @PreAuthorize("hasAuthority('USER_LIST')")
  @Transactional(readOnly = true)
  public Map<String, Object> list(@RequestParam Map<String, String> q) {
    int page = AdminSupport.page(q.get("page")), size = support.pageSize(q.get("size"));
    var where = new StringBuilder(" where 1=1");
    var args = new LinkedHashMap<String, Object>();
    String search = q.getOrDefault("q", "").strip();
    if (!search.isEmpty()) {
      where.append(" and (u.normalized_username like :q or lower(u.username) like :q or lower(u.full_name) like :q)");
      args.put("q", "%" + search.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
    }
    String status = q.getOrDefault("status", "").toUpperCase(Locale.ROOT);
    if (Set.of("ACTIVE", "SUSPENDED", "DELETED", "PENDING").contains(status)) {
      where.append(" and u.status=:status");
      args.put("status", status);
    }
    String tg = q.getOrDefault("telegram", "");
    if (tg.equals("connected")) where.append(" and a.id is not null");
    if (tg.equals("none")) where.append(" and a.id is null");
    var range = Map.of("registered_from", "u.created_at >=", "registered_to", "u.created_at <", "login_from", "u.last_login >=", "login_to", "u.last_login <");
    for (var e : range.entrySet()) {
      String v = q.get(e.getKey());
      if (v == null || v.isBlank()) continue;
      var day = java.time.LocalDate.parse(v);
      if (e.getKey().endsWith("_to")) day = day.plusDays(1);
      where.append(" and ").append(e.getValue()).append(" cast(:").append(e.getKey()).append(" as date) at time zone '").append(support.tz()).append("'");
      args.put(e.getKey(), day);
    }
    String sort = SORT.getOrDefault(q.getOrDefault("sort", "created_at"), "u.created_at");
    String dir = "asc".equalsIgnoreCase(q.get("dir")) ? "asc" : "desc";
    long total = ((Number) db.jdbc.sql("select count(*)" + LIST_FROM + where).params(args).query().singleRow().get("count")).longValue();
    args.put("limit", size);
    args.put("offset", (long) page * size);
    var rows = db.jdbc.sql(
            """
            select u.id,u.full_name,u.username,u.phone_number,u.status,u.created_at,u.last_login,
              (select (extract(epoch from av.updated_at)*1000)::bigint from user_avatars av where av.user_id=u.id and u.use_telegram_photo) avatar_version,
              a.id is not null telegram_connected,a.telegram_username,
              greatest(u.last_login,a.last_active_at,act.at) last_activity
            """ + LIST_FROM + where + " order by " + sort + " " + dir + " nulls last, u.id limit :limit offset :offset")
        .params(args)
        .query()
        .listOfRows();
    var content = new ArrayList<Map<String, Object>>();
    for (var r : rows) content.add(summary(r));
    audit.success("USER_LIST_ACCESSED", "USERS", null, null, null, Map.of("page", page, "size", size, "search", !search.isEmpty()));
    return AdminSupport.page(content, page, size, total);
  }

  private static Map<String, Object> summary(Map<String, Object> r) {
    var m = new LinkedHashMap<String, Object>();
    m.put("id", r.get("id"));
    m.put("full_name", r.get("full_name"));
    m.put("username", r.get("username"));
    m.put("phone_masked", maskPhone(r.get("phone_number")));
    m.put("role", "USER");
    m.put("status", r.get("status"));
    m.put("telegram_connected", r.get("telegram_connected"));
    m.put("telegram_username", r.get("telegram_username"));
    m.put("avatar_version", r.get("avatar_version"));
    m.put("created_at", iso(r.get("created_at")));
    m.put("last_login", iso(r.get("last_login")));
    m.put("last_activity", iso(r.get("last_activity")));
    return m;
  }

  @GetMapping("/statistics")
  @PreAuthorize("hasAuthority('USER_LIST')")
  @Transactional(readOnly = true)
  public Map<String, Object> statistics() {
    return db.row(
        """
        select count(*) total,
          count(*) filter (where u.status='ACTIVE') active,
          count(*) filter (where u.status='SUSPENDED') suspended,
          count(*) filter (where u.status='DELETED') deleted,
          count(*) filter (where (u.created_at at time zone :tz)::date >= date_trunc('month', (now() at time zone :tz))::date) new_this_month,
          count(*) filter (where exists (select 1 from telegram_accounts a where a.user_id=u.id and a.status<>'DISCONNECTED')) telegram_connected
        from users u join user_roles ur on ur.user_id=u.id and ur.role_id=1
        """,
        "tz", support.tz());
  }

  // ------------------------------------------------------------------ details

  @GetMapping("/{id}")
  @PreAuthorize("hasAuthority('USER_VIEW')")
  @Transactional(readOnly = true)
  public Map<String, Object> detail(@PathVariable UUID id) {
    support.target(id);
    var u = db.row(
        """
        select u.id,u.full_name,u.username,u.status,u.status_reason,u.status_changed_at,u.deleted_at,u.phone_number,
          (select (extract(epoch from av.updated_at)*1000)::bigint from user_avatars av where av.user_id=u.id and u.use_telegram_photo) avatar_version,
          u.phone_number_source,u.phone_number_shared_at,u.created_at,u.updated_at,u.last_login,u.version,
          u.password_hash is not null password_configured,u.password_changed_at,u.failed_logins,u.locked_until,
          p.language,p.currency,p.timezone,
          a.telegram_user_id,a.telegram_chat_id,a.telegram_username,a.linked_at,a.verified_at,a.last_active_at,a.status telegram_status,
          tp.daily_summary_enabled daily_summary,tp.weekly_summary_enabled weekly_summary,tp.monthly_summary_enabled monthly_summary,tp.budget_alerts,tp.bill_reminders,
          (select count(*) from auth_sessions s where s.user_id=u.id and s.revoked_at is null and s.expires_at>now()) active_sessions,
          (select max(created_at) from audit_logs l where l.user_id=u.id) last_activity
        from users u left join user_preferences p on p.user_id=u.id
        left join telegram_accounts a on a.user_id=u.id and a.status<>'DISCONNECTED'
        left join telegram_preferences tp on tp.telegram_account_id=a.id
        where u.id=:id
        """,
        "id", id);
    var overview = new LinkedHashMap<String, Object>();
    for (String k : List.of("id", "full_name", "username", "status", "status_reason", "language", "currency", "timezone", "version"))
      overview.put(k, u.get(k));
    overview.put("role", "USER");
    overview.put("avatar_version", u.get("avatar_version"));
    overview.put("phone_masked", maskPhone(u.get("phone_number")));
    for (String k : List.of("created_at", "updated_at", "last_login", "last_activity", "status_changed_at", "deleted_at"))
      overview.put(k, iso(u.get(k)));
    var tg = new LinkedHashMap<String, Object>();
    tg.put("connected", u.get("telegram_user_id") != null);
    tg.put("status", u.get("telegram_status"));
    tg.put("telegram_username", u.get("telegram_username"));
    tg.put("telegram_user_id_masked", maskId(u.get("telegram_user_id")));
    tg.put("chat_id_masked", maskId(u.get("telegram_chat_id")));
    tg.put("linked_at", iso(u.get("linked_at")));
    tg.put("verified_at", iso(u.get("verified_at")));
    tg.put("last_interaction", iso(u.get("last_active_at")));
    tg.put("phone_shared", u.get("phone_number") != null);
    tg.put("phone_shared_at", iso(u.get("phone_number_shared_at")));
    var notes = new LinkedHashMap<String, Object>();
    for (String k : List.of("daily_summary", "weekly_summary", "monthly_summary", "budget_alerts", "bill_reminders")) notes.put(k, u.get(k));
    tg.put("notifications", notes);
    var sec = new LinkedHashMap<String, Object>();
    sec.put("password_configured", u.get("password_configured"));
    sec.put("password_changed_at", iso(u.get("password_changed_at")));
    sec.put("last_login", iso(u.get("last_login")));
    sec.put("failed_logins", u.get("failed_logins"));
    sec.put("locked_until", iso(u.get("locked_until")));
    sec.put("active_sessions", u.get("active_sessions"));
    sec.put("telegram_recovery_available", u.get("verified_at") != null || u.get("linked_at") != null);
    audit.success("USER_PROFILE_VIEWED", "USERS", id, null, null, null);
    return Map.of("overview", overview, "telegram", tg, "security", sec);
  }

  // ------------------------------------------------------------------ edit (allow-listed fields only)

  /** Allow-list: these fields and nothing else (role, password, Telegram identity, money: never). */
  public record UpdateRequest(String full_name, String username, String language, String timezone, String reason, Integer version) {}

  @PatchMapping("/{id}")
  @PreAuthorize("hasAuthority('USER_UPDATE')")
  @Transactional
  public Map<String, Object> update(@PathVariable UUID id, @RequestBody UpdateRequest body) {
    var t = support.target(id);
    if (body.version() == null) throw bad("Reload the user and try again (missing version).");
    var before = db.row(
        "select u.full_name,u.username,p.language,p.timezone from users u left join user_preferences p on p.user_id=u.id where u.id=:id",
        "id", id);
    String name = body.full_name() == null ? (String) before.get("full_name") : Usernames.fullName(body.full_name());
    String username = (String) before.get("username");
    boolean usernameChanged = false;
    if (body.username() != null && !Usernames.normalize(body.username()).equals(Usernames.normalize(username))) {
      String problem = Usernames.problem(body.username());
      if (problem != null) throw bad(problem);
      if (!usernames.available(Usernames.normalize(body.username()), id, null))
        throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is taken.");
      login.requireStepUp();
      reason(body.reason());
      username = Usernames.display(body.username());
      usernameChanged = true;
    }
    String language = body.language() == null ? (String) before.get("language") : body.language();
    if (!Set.of("en", "km").contains(language)) throw bad("Language must be en or km.");
    String timezone = body.timezone() == null ? (String) before.get("timezone") : body.timezone();
    try {
      ZoneId.of(timezone);
    } catch (RuntimeException e) {
      throw bad("Unknown time zone.");
    }
    int n = db.run(
        """
        update users set full_name=:f,username=:un,normalized_username=:n,version=version+1,updated_at=now()
        where id=:id and version=:v
        """,
        "f", name, "un", username, "n", Usernames.normalize(username), "id", id, "v", body.version());
    if (n == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Someone changed this user meanwhile. Reload and try again.");
    db.run("update user_preferences set language=:l,timezone=:tz where user_id=:id", "l", language, "tz", timezone, "id", id);
    var after = new LinkedHashMap<String, Object>();
    after.put("full_name", name);
    after.put("username", username);
    after.put("language", language);
    after.put("timezone", timezone);
    var beforeClean = new LinkedHashMap<String, Object>();
    before.forEach((k, v) -> beforeClean.put(k, v));
    audit.success("USER_PROFILE_UPDATED", "USERS", id, body.reason(), beforeClean, after);
    if (usernameChanged) telegram.notify(id, "auth.account.username", username);
    cache.clear();
    return detail(id);
  }

  // ------------------------------------------------------------------ status

  public record StatusRequest(String status, String reason) {}

  @PatchMapping("/{id}/status")
  @PreAuthorize("hasAuthority('USER_STATUS_UPDATE')")
  @Transactional
  public Map<String, Object> status(@PathVariable UUID id, @RequestBody StatusRequest body) {
    var t = support.target(id);
    String current = (String) t.get("status"), next = String.valueOf(body.status()).toUpperCase(Locale.ROOT);
    String reason = reason(body.reason());
    login.requireStepUp();
    switch (next) {
      case "SUSPENDED" -> {
        requireAuthority("USER_SUSPEND");
        if (!current.equals("ACTIVE")) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only active accounts can be suspended.");
        setStatus(id, "SUSPENDED", reason);
        tokens.revokeAll(id, null, "ACCOUNT_SUSPENDED");
        audit.success("USER_SUSPENDED", "USERS", id, reason, Map.of("status", current), Map.of("status", "SUSPENDED"));
        telegram.notify(id, "auth.account.suspended", reason);
      }
      case "ACTIVE" -> {
        requireAuthority("USER_ACTIVATE");
        if (!current.equals("SUSPENDED")) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only suspended accounts can be reactivated.");
        setStatus(id, "ACTIVE", reason);
        audit.success("USER_ACTIVATED", "USERS", id, reason, Map.of("status", current), Map.of("status", "ACTIVE"));
        telegram.notify(id, "auth.account.reactivated");
      }
      default -> throw bad("Status must be SUSPENDED or ACTIVE.");
    }
    cache.clear();
    return detail(id);
  }

  private void setStatus(UUID id, String status, String reason) {
    db.run(
        """
        update users set status=:s,status_reason=:r,status_changed_at=now(),status_changed_by=:by,
          version=version+1,updated_at=now() where id=:id
        """,
        "s", status, "r", reason, "by", AdminAudit.actor(), "id", id);
  }

  private static void requireAuthority(String permission) {
    var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || auth.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals(permission)))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  }

  // ------------------------------------------------------------------ logical deletion and restore

  public record DeleteRequest(String reason, String confirm_username) {}

  /** Logical deletion: the account is deactivated; no row of any table is deleted. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasAuthority('USER_SOFT_DELETE')")
  @Transactional
  public Map<String, Object> delete(@PathVariable UUID id, @RequestBody DeleteRequest body) {
    var t = support.target(id);
    String reason = reason(body.reason());
    if (body.confirm_username() == null || !Usernames.normalize(body.confirm_username()).equals(Usernames.normalize((String) t.get("username"))))
      throw bad("Type the username to confirm.");
    login.requireStepUp();
    if ("DELETED".equals(t.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "This account is already deleted.");
    db.run(
        """
        update users set status='DELETED',status_reason=:r,status_changed_at=now(),status_changed_by=:by,
          deleted_at=now(),deleted_by=:by,version=version+1,updated_at=now() where id=:id
        """,
        "r", reason, "by", AdminAudit.actor(), "id", id);
    tokens.revokeAll(id, null, "ACCOUNT_DELETED");
    audit.success("USER_SOFT_DELETED", "USERS", id, reason, Map.of("status", t.get("status")), Map.of("status", "DELETED"));
    telegram.notify(id, "auth.account.deleted", reason);
    cache.clear();
    return Map.of("status", "DELETED", "financial_records", "preserved");
  }

  public record ReasonRequest(String reason) {}

  @PostMapping("/{id}/restore")
  @PreAuthorize("hasAuthority('USER_RESTORE')")
  @Transactional
  public Map<String, Object> restore(@PathVariable UUID id, @RequestBody ReasonRequest body) {
    var t = support.target(id);
    String reason = reason(body.reason());
    login.requireStepUp();
    if (!"DELETED".equals(t.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only deleted accounts can be restored.");
    db.run(
        """
        update users set status='ACTIVE',status_reason=:r,status_changed_at=now(),status_changed_by=:by,
          deleted_at=null,deleted_by=null,version=version+1,updated_at=now() where id=:id
        """,
        "r", reason, "by", AdminAudit.actor(), "id", id);
    audit.success("USER_RESTORED", "USERS", id, reason, Map.of("status", "DELETED"), Map.of("status", "ACTIVE"));
    telegram.notify(id, "auth.account.restored");
    cache.clear();
    return detail(id);
  }

  // ------------------------------------------------------------------ administrator-initiated password reset

  /**
   * Never sets or reveals a password or code: the user is asked, in their own Telegram chat, to
   * reset through the normal Forgot password flow. The current password keeps working until then.
   */
  @PostMapping("/{id}/reset-password")
  @PreAuthorize("hasAuthority('USER_PASSWORD_RESET_REQUEST')")
  @Transactional
  public Map<String, Object> resetPassword(@PathVariable UUID id, @RequestBody ReasonRequest body) {
    var t = support.target(id);
    String reason = reason(body.reason());
    login.requireStepUp();
    if (!"ACTIVE".equals(t.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only active accounts can reset their password.");
    boolean recent = !db.rows(
            "select 1 from admin_password_resets where target_user_id=:u and created_at>now()-interval '10 minutes'",
            "u", id)
        .isEmpty();
    if (recent) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "A reset was requested in the last 10 minutes.");
    UUID request = db.insert(
        "insert into admin_password_resets(target_user_id,requested_by,reason,expires_at) values(:u,:by,:r,now()+interval '24 hours') returning id",
        "u", id, "by", AdminAudit.actor(), "r", reason);
    String url = telegram.baseUrl() + "/?forgot=" + java.net.URLEncoder.encode((String) t.get("username"), java.nio.charset.StandardCharsets.UTF_8);
    var keyboard = TelegramApi.keyboard(List.of(TelegramApi.link("🔐 Reset password", url)));
    boolean sent = telegram.notifyNow(id, "auth.admin.reset", keyboard);
    String status = sent ? "NOTIFICATION_SENT" : "DELIVERY_FAILED";
    db.run("update admin_password_resets set status=:s,updated_at=now() where id=:id", "s", status, "id", request);
    audit.success("USER_PASSWORD_RESET_REQUESTED", "SECURITY", id, reason, null, Map.of("delivery", status));
    return Map.of("request_id", request, "status", status);
  }

  @GetMapping("/{id}/password-reset-status")
  @PreAuthorize("hasAuthority('USER_PASSWORD_RESET_REQUEST')")
  public Map<String, Object> resetStatus(@PathVariable UUID id) {
    support.target(id);
    db.run(
        "update admin_password_resets set status='EXPIRED',updated_at=now() where target_user_id=:u and status in ('REQUESTED','NOTIFICATION_SENT') and expires_at<now()",
        "u", id);
    return db.rows(
            "select id,status,reason,created_at,expires_at,updated_at from admin_password_resets where target_user_id=:u order by created_at desc limit 1",
            "u", id)
        .stream()
        .findFirst()
        .map(r -> {
          var m = new LinkedHashMap<String, Object>();
          m.put("request_id", r.get("id"));
          m.put("status", r.get("status"));
          m.put("reason", r.get("reason"));
          m.put("created_at", iso(r.get("created_at")));
          m.put("expires_at", iso(r.get("expires_at")));
          m.put("updated_at", iso(r.get("updated_at")));
          return (Map<String, Object>) m;
        })
        .orElse(Map.of("status", "NONE"));
  }

  // ------------------------------------------------------------------ sessions

  private String ref(Object sessionId) {
    return policy.digest("session-ref", sessionId.toString()).substring(0, 20);
  }

  /** The user's profile photo copied from Telegram (display only; not audited per image). */
  @GetMapping("/{id}/avatar")
  @PreAuthorize("hasAuthority('USER_VIEW')")
  @Transactional(readOnly = true)
  public org.springframework.http.ResponseEntity<byte[]> avatar(@PathVariable UUID id) {
    support.target(id);
    var rows = db.rows(
        "select av.content,av.content_type from user_avatars av join users u on u.id=av.user_id where av.user_id=:id and u.use_telegram_photo",
        "id", id);
    return com.finora.user.Avatars.serve(rows.isEmpty() ? null : rows.getFirst());
  }

  @GetMapping("/{id}/sessions")
  @PreAuthorize("hasAuthority('USER_VIEW')")
  @Transactional(readOnly = true)
  public List<Map<String, Object>> sessions(@PathVariable UUID id) {
    support.target(id);
    var out = new ArrayList<Map<String, Object>>();
    for (var s : db.rows(
        """
        select id,created_at,last_used_at,user_agent,remember,revoked_at,revoke_reason,expires_at,
          revoked_at is null and expires_at>now() active
        from auth_sessions where user_id=:u order by created_at desc limit 20
        """,
        "u", id)) {
      var m = new LinkedHashMap<String, Object>();
      m.put("ref", ref(s.get("id")));
      m.put("created_at", iso(s.get("created_at")));
      m.put("last_activity", iso(s.get("last_used_at")));
      m.put("device", com.finora.security.PasswordAuth.device((String) s.get("user_agent")));
      m.put("remembered", s.get("remember"));
      m.put("status", Boolean.TRUE.equals(s.get("active")) ? "ACTIVE" : s.get("revoked_at") != null ? "REVOKED" : "EXPIRED");
      out.add(m);
    }
    return out;
  }

  @PostMapping("/{id}/revoke-sessions")
  @PreAuthorize("hasAuthority('USER_SESSION_REVOKE')")
  @Transactional
  public Map<String, Object> revokeAll(@PathVariable UUID id, @RequestBody ReasonRequest body) {
    support.target(id);
    String reason = reason(body.reason());
    login.requireStepUp();
    int n = tokens.revokeAll(id, null, "ADMIN_REVOKED");
    audit.success("USER_ALL_SESSIONS_REVOKED", "SECURITY", id, reason, null, Map.of("revoked", n));
    if (n > 0) telegram.notify(id, "auth.account.sessions");
    return Map.of("revoked", n);
  }

  @PostMapping("/{id}/sessions/{ref}/revoke")
  @PreAuthorize("hasAuthority('USER_SESSION_REVOKE')")
  @Transactional
  public Map<String, Object> revokeOne(@PathVariable UUID id, @PathVariable String ref, @RequestBody ReasonRequest body) {
    support.target(id);
    String reason = reason(body.reason());
    login.requireStepUp();
    for (var s : db.rows("select id from auth_sessions where user_id=:u and revoked_at is null", "u", id))
      if (AuthPolicy.same(ref(s.get("id")), ref)) {
        tokens.revoke((UUID) s.get("id"), "ADMIN_REVOKED");
        audit.success("USER_SESSION_REVOKED", "SECURITY", id, reason, null, Map.of("session", ref));
        telegram.notify(id, "auth.account.sessions");
        return Map.of("revoked", 1);
      }
    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Session not found or already ended.");
  }

  // ------------------------------------------------------------------ activity

  @GetMapping("/{id}/activity")
  @PreAuthorize("hasAuthority('USER_VIEW')")
  @Transactional(readOnly = true)
  public Map<String, Object> activity(@PathVariable UUID id, @RequestParam Map<String, String> q) {
    support.target(id);
    int page = AdminSupport.page(q.get("page")), size = support.pageSize(q.get("size"));
    // Account and security events only (no transaction content).
    String events =
        """
        select created_at,action,'USER' source,null reason from audit_logs where user_id=:u
          and action in ('ACCOUNT_REGISTERED','ACCOUNT_MIGRATED','SIGNED_IN','PASSWORD_CHANGED','PASSWORD_RESET',
            'TELEGRAM_LINKED','PHONE_NUMBER_SHARED','PHONE_NUMBER_REMOVED','SIGNED_OUT_EVERYWHERE','OTHER_DEVICES_SIGNED_OUT')
        union all
        select created_at,action,'ADMIN' source,reason from admin_audit_logs where target_user_id=:u
          and action not in ('USER_PROFILE_VIEWED','USER_FINANCIAL_SUMMARY_VIEWED')
        """;
    long total = ((Number) db.row("select count(*) n from (" + events + ") e", "u", id).get("n")).longValue();
    var rows = db.rows("select * from (" + events + ") e order by created_at desc limit :l offset :o", "u", id, "l", size, "o", (long) page * size);
    var content = new ArrayList<Map<String, Object>>();
    for (var r : rows)
      content.add(new LinkedHashMap<>(Map.of(
          "at", iso(r.get("created_at")), "action", r.get("action"), "source", r.get("source"),
          "reason", Objects.toString(r.get("reason"), ""))));
    return AdminSupport.page(content, page, size, total);
  }
}
