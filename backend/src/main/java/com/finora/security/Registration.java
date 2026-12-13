package com.finora.security;

import com.finora.common.Db;
import com.finora.telegram.AdminAlerts;
import com.finora.telegram.TelegramIdentity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Registration (new account) and migration (existing account) through Telegram identity:
 *
 * <pre>
 * init → TELEGRAM_PENDING  (deep link t.me/FinoraPeronalFinanceBot?start=reg_…)
 *      → TELEGRAM_CONNECTED (confirmed in the bot) → OTP_PENDING (code sent to the private chat)
 *      → OTP_VERIFIED (code entered here) → COMPLETED (password created, account active)
 * </pre>
 *
 * Every step after init is located through the HttpOnly FINORA_REG cookie of the browser that
 * started it, and the backend enforces the order: no step can be skipped by calling an endpoint
 * directly. Completion locks the request row, so a retried completion never creates a second
 * account or second set of defaults.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class Registration {
  private final Db db;
  private final AuthPolicy policy;
  private final Usernames usernames;
  private final Passwords passwords;
  private final Otp otp;
  private final RateLimits limits;
  private final AuthCookies cookies;
  private final TelegramIdentity telegram;
  private final Identity identity;
  private final Tokens tokens;
  private final AdminAlerts alerts;

  @org.springframework.beans.factory.annotation.Autowired
  private com.finora.telegram.TelegramAvatars avatars;

  public Registration(
      Db db, AuthPolicy policy, Usernames usernames, Passwords passwords, Otp otp, RateLimits limits,
      AuthCookies cookies, TelegramIdentity telegram, Identity identity, Tokens tokens,
      AdminAlerts alerts) {
    this.db = db;
    this.policy = policy;
    this.usernames = usernames;
    this.passwords = passwords;
    this.otp = otp;
    this.limits = limits;
    this.cookies = cookies;
    this.telegram = telegram;
    this.identity = identity;
    this.tokens = tokens;
    this.alerts = alerts;
  }

  public record Profile(String full_name, String username) {}

  public record UsernameCheck(String username) {}

  public record Code(String code) {}

  public record NewPassword(String password, String confirm_password) {}

  // ------------------------------------------------------------------ username availability

  @PostMapping("/username/check")
  public Map<String, Object> check(@RequestBody UsernameCheck body, HttpServletRequest req) {
    limits.hit("username-check:ip:" + RateLimits.ip(req), 60, 60);
    String problem = Usernames.problem(body.username());
    if (problem != null) return Map.of("available", false, "problem", problem);
    UUID self = migratingUser().orElse(null);
    boolean free = usernames.available(Usernames.normalize(body.username()), self, current(req).map(r -> (UUID) r.get("id")).orElse(null));
    return free ? Map.of("available", true) : Map.of("available", false, "problem", "That username is taken.");
  }

  // ------------------------------------------------------------------ start

  @PostMapping("/register/init")
  @Transactional
  public Map<String, Object> init(@RequestBody Profile body, HttpServletRequest req, HttpServletResponse res) {
    if (migratingUser().isPresent())
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Finish upgrading your existing account instead.");
    limits.hit("register:ip:" + RateLimits.ip(req), 10, 3600);
    limits.hit("register:global", 500, 3600);
    return start("REGISTRATION", null, Usernames.fullName(body.full_name()), body.username(), req, res);
  }

  /** Existing account: signed in with its current password (ownership), choose the native username. */
  @PostMapping("/migration/init")
  @Transactional
  public Map<String, Object> migrationInit(@RequestBody Profile body, HttpServletRequest req, HttpServletResponse res) {
    UUID user = migratingUser().orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "No account upgrade is pending."));
    limits.hit("migration:user:" + user, 10, 3600);
    String name = (String) db.row("select full_name from users where id=:u", "u", user).get("full_name");
    String fullName = body.full_name() == null || body.full_name().isBlank() ? name : Usernames.fullName(body.full_name());
    return start("MIGRATION", user, fullName, body.username(), req, res);
  }

  private Map<String, Object> start(String kind, UUID user, String fullName, String rawUsername, HttpServletRequest req, HttpServletResponse res) {
    String problem = Usernames.problem(rawUsername);
    if (problem != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problem);
    String normalized = Usernames.normalize(rawUsername);
    // The browser's earlier request (if any) is replaced.
    current(req).ifPresent(r -> cancel((UUID) r.get("id")));
    if (!usernames.available(normalized, user, null))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is taken.");
    String token = AuthPolicy.token(32), binding = AuthPolicy.token(32), code = AuthPolicy.token(9);
    UUID id;
    try {
      id = db.insert(
          """
          insert into auth_registrations(kind,user_id,full_name,username,normalized_username,token_hash,browser_binding_hash,code,
            status,token_expires_at,expires_at)
          values(:k,:u,:f,:un,:n,:t,:b,:c,'TELEGRAM_PENDING',now()+make_interval(secs=>:tt),now()+make_interval(secs=>:rt)) returning id
          """,
          "k", kind, "u", user, "f", fullName, "un", Usernames.display(rawUsername), "n", normalized,
          "t", TelegramIdentity.hashToken(policy, token), "b", policy.digest("browser", binding), "c", code,
          "tt", policy.registrationTokenTtlSeconds, "rt", policy.registrationTtlSeconds);
    } catch (org.springframework.dao.DuplicateKeyException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is taken.");
    }
    cookies.set(res, AuthCookies.REGISTRATION, binding, Duration.ofSeconds(policy.registrationTtlSeconds));
    var out = status(id);
    out.put("deep_link", link(kind, token));
    return out;
  }

  private String link(String kind, String token) {
    // Telegram start payloads: up to 64 characters of A-Z a-z 0-9 _ - (here 4 + 43).
    return "https://t.me/" + telegram.botUsername() + "?start=" + (kind.equals("MIGRATION") ? "mig_" : "reg_") + token;
  }

  // ------------------------------------------------------------------ status, cancel, new link

  @GetMapping({"/register/status", "/migration/status"})
  public Map<String, Object> status(HttpServletRequest req) {
    return status((UUID) require(req).get("id"));
  }

  @PostMapping({"/register/cancel", "/migration/cancel"})
  @Transactional
  public Map<String, Object> cancel(HttpServletRequest req, HttpServletResponse res) {
    current(req).ifPresent(r -> cancel((UUID) r.get("id")));
    cookies.clear(res, AuthCookies.REGISTRATION);
    return Map.of("status", "CANCELLED");
  }

  private void cancel(UUID id) {
    db.run("update auth_registrations set status='CANCELLED',updated_at=now() where id=:id and status not in ('COMPLETED','EXPIRED','CANCELLED')", "id", id);
  }

  @PostMapping({"/register/regenerate-link", "/migration/regenerate-link"})
  @Transactional
  public Map<String, Object> regenerate(HttpServletRequest req) {
    var r = require(req);
    UUID id = (UUID) r.get("id");
    limits.hit("register-link:" + id, 10, 3600);
    var rows = db.rows("select status,kind,expires_at>now() live from auth_registrations where id=:id for update", "id", id);
    var row = rows.getFirst();
    if (!"TELEGRAM_PENDING".equals(row.get("status")) || !Boolean.TRUE.equals(row.get("live")))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "This registration can no longer be connected. Start again.");
    String token = AuthPolicy.token(32);
    db.run(
        """
        update auth_registrations set token_hash=:t,token_consumed_at=null,token_expires_at=now()+make_interval(secs=>:tt),
          problem=null,telegram_user_id=null,telegram_chat_id=null,telegram_username=null,telegram_first_name=null,
          telegram_last_name=null,telegram_language_code=null,updated_at=now(),version=version+1 where id=:id
        """,
        "t", TelegramIdentity.hashToken(policy, token), "tt", policy.registrationTokenTtlSeconds, "id", id);
    var out = status(id);
    out.put("deep_link", link((String) row.get("kind"), token));
    return out;
  }

  // ------------------------------------------------------------------ code

  @PostMapping({"/register/resend-otp", "/migration/resend-otp"})
  @Transactional
  public Map<String, Object> resend(HttpServletRequest req) {
    var r = require(req);
    UUID id = (UUID) r.get("id");
    if (!List.of("TELEGRAM_CONNECTED", "OTP_PENDING").contains(r.get("status")))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Connect Telegram first.");
    String lang = Objects.toString(r.get("telegram_language_code"), "en").startsWith("km") ? "km" : "en";
    if (!telegram.sendRegistrationCode(id, lang))
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "We couldn't send the code through Telegram. Make sure you haven't blocked @" + telegram.botUsername() + ", then try again.");
    return status(id);
  }

  @PostMapping({"/register/verify-otp", "/migration/verify-otp"})
  public Map<String, Object> verify(@RequestBody Code body, HttpServletRequest req) {
    var r = require(req);
    UUID id = (UUID) r.get("id");
    if (!"OTP_PENDING".equals(r.get("status")))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Request a verification code first.");
    limits.hit("register-verify:" + id, 20, 3600);
    var purpose = "MIGRATION".equals(r.get("kind")) ? Otp.Purpose.ACCOUNT_MIGRATION : Otp.Purpose.REGISTRATION;
    var result = otp.verify(purpose, Otp.Subject.registration(id), body.code() == null ? null : body.code().strip(), null);
    Otp.require(result);
    db.run("update auth_registrations set status='OTP_VERIFIED',problem=null,updated_at=now(),version=version+1 where id=:id and status='OTP_PENDING'", "id", id);
    return status(id);
  }

  // ------------------------------------------------------------------ complete

  @PostMapping({"/register/complete", "/migration/complete"})
  @Transactional
  public Map<String, Object> complete(@RequestBody NewPassword body, HttpServletRequest req, HttpServletResponse res) {
    UUID id = (UUID) require(req).get("id");
    var r = db.row("select * from auth_registrations where id=:id for update", "id", id);
    if ("COMPLETED".equals(r.get("status")))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "This account is already set up. Sign in with your username and password.");
    if (!"OTP_VERIFIED".equals(r.get("status")))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Verify your Telegram code first.");
    boolean migration = "MIGRATION".equals(r.get("kind"));
    String username = (String) r.get("username"), normalized = (String) r.get("normalized_username");
    passwords.validate(body.password(), body.confirm_password(), normalized, (String) r.get("full_name"));
    String hash = passwords.hash(body.password());
    long tgUser = ((Number) r.get("telegram_user_id")).longValue(), chat = ((Number) r.get("telegram_chat_id")).longValue();
    boolean phone = "SHARED".equals(r.get("phone_status")) && r.get("phone_number") != null;
    UUID user;
    try {
      if (migration) {
        user = (UUID) r.get("user_id");
        db.lock(user);
        db.run(
            """
            update users set username=:un,normalized_username=:n,password_hash=:h,password_changed_at=now(),must_change_password=false,
              auth_migration_required=false,otp_hash=null,otp_expires_at=null,failed_logins=0,locked_until=null,updated_at=now() where id=:u
            """,
            "un", username, "n", normalized, "h", hash, "u", user);
      } else {
        user = db.insert(
            """
            insert into users(username,normalized_username,full_name,password_hash,password_changed_at,status,auth_migration_required)
            values(:un,:n,:f,:h,now(),'ACTIVE',false) returning id
            """,
            "un", username, "n", normalized, "f", r.get("full_name"), "h", hash);
        identity.seedDefaults(user);
        // Role assigned by the backend only; never taken from the request (USER, Finora 1.8).
        db.run("insert into user_roles(user_id,role_id) values(:u,1) on conflict (user_id) do nothing", "u", user);
      }
      if (phone)
        db.run(
            "update users set phone_number=:p,phone_number_source='TELEGRAM_CONTACT',phone_number_shared_at=:at where id=:u",
            "p", r.get("phone_number"), "at", r.get("phone_number_shared_at"), "u", user);
      linkTelegram(user, r, tgUser, chat);
    } catch (org.springframework.dao.DuplicateKeyException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "That username or Telegram account is already registered.");
    }
    db.run("update auth_registrations set status='COMPLETED',user_id=:u,completed_at=now(),updated_at=now() where id=:id", "u", user, "id", id);
    db.audit(user, migration ? "ACCOUNT_MIGRATED" : "ACCOUNT_REGISTERED", user);
    if (migration) {
      // Ownership was proven with the old password; the new password starts a fresh session.
      tokens.revokeAll(user, null, "ACCOUNT_MIGRATED");
      telegram.notify(user, "auth.migrated", username);
    } else {
      alerts.accountCreated(user, "Telegram sign-up");
      telegram.notify(user, "auth.welcome", r.get("full_name"));
    }
    // Copy the Telegram profile photo once the account is committed (best effort, Finora 1.10).
    if (avatars != null) avatars.refreshAfterCommit(user);
    tokens.signIn(user, false, req, res);
    cookies.clear(res, AuthCookies.REGISTRATION);
    var out = new LinkedHashMap<String, Object>();
    out.put("status", "COMPLETED");
    out.put("username", username);
    return out;
  }

  private void linkTelegram(UUID user, Map<String, Object> r, long tgUser, long chat) {
    var existing = db.rows("select id from telegram_accounts where user_id=:u and status<>'DISCONNECTED'", "u", user);
    if (!existing.isEmpty()) {
      db.run(
          """
          update telegram_accounts set telegram_user_id=:t,telegram_chat_id=:c,telegram_username=:un,first_name=:fn,last_name=:ln,
            language_code=:lc,verified_at=now(),status='CONNECTED',updated_at=now() where id=:id
          """,
          "t", tgUser, "c", chat, "un", r.get("telegram_username"), "fn", r.get("telegram_first_name"), "ln", r.get("telegram_last_name"),
          "lc", r.get("telegram_language_code"), "id", existing.getFirst().get("id"));
      return;
    }
    UUID account = db.insert(
        """
        insert into telegram_accounts(user_id,telegram_user_id,telegram_chat_id,telegram_username,first_name,last_name,language_code,verified_at)
        values(:u,:t,:c,:un,:fn,:ln,:lc,now()) returning id
        """,
        "u", user, "t", tgUser, "c", chat, "un", r.get("telegram_username"), "fn", r.get("telegram_first_name"),
        "ln", r.get("telegram_last_name"), "lc", r.get("telegram_language_code"));
    String lang = Objects.toString(r.get("telegram_language_code"), "en").startsWith("km") ? "km" : "en";
    db.run("insert into telegram_preferences(telegram_account_id,language) values(:a,:l)", "a", account, "l", lang);
    db.audit(user, "TELEGRAM_LINKED", account);
  }

  // ------------------------------------------------------------------ helpers

  /** The signed-in user who still has to migrate, if any. */
  private Optional<UUID> migratingUser() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !(auth.getPrincipal() instanceof FinoraPrincipal p)) return Optional.empty();
    var rows = db.rows("select 1 from users where id=:u and auth_migration_required", "u", p.id());
    return rows.isEmpty() ? Optional.empty() : Optional.of(p.id());
  }

  /** The open request bound to this browser (by its FINORA_REG cookie). */
  private Optional<Map<String, Object>> current(HttpServletRequest req) {
    String binding = AuthCookies.read(req, AuthCookies.REGISTRATION);
    if (binding == null) return Optional.empty();
    db.run(
        "update auth_registrations set status='EXPIRED',updated_at=now() where browser_binding_hash=:b and status not in ('COMPLETED','EXPIRED','CANCELLED') and expires_at<now()",
        "b", policy.digest("browser", binding));
    return db.rows(
            "select id,kind,user_id,status,telegram_language_code from auth_registrations where browser_binding_hash=:b order by created_at desc limit 1",
            "b", policy.digest("browser", binding))
        .stream()
        .findFirst();
  }

  private Map<String, Object> require(HttpServletRequest req) {
    var r = current(req).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Your sign-up session has ended. Start again."));
    if (List.of("EXPIRED", "CANCELLED").contains(r.get("status")))
      throw new ResponseStatusException(HttpStatus.GONE, "Your sign-up session has expired. Start again.");
    // A migration belongs to the signed-in account that started it.
    if ("MIGRATION".equals(r.get("kind")) && !Objects.equals(r.get("user_id"), migratingUser().orElse(null)) && !"COMPLETED".equals(r.get("status")))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    return r;
  }

  static String iso(Object t) {
    if (t instanceof java.sql.Timestamp ts) return ts.toInstant().toString();
    if (t instanceof java.time.OffsetDateTime o) return o.toInstant().toString();
    return t == null ? null : t.toString();
  }

  /** Public view of a request: no token, chat id, Telegram user id or phone number. */
  private Map<String, Object> status(UUID id) {
    var r = db.row(
        """
        select kind,status,problem,full_name,username,telegram_username,telegram_user_id is not null claimed,phone_status,
          token_expires_at,expires_at,token_consumed_at is not null link_used from auth_registrations where id=:id
        """,
        "id", id);
    var out = new LinkedHashMap<String, Object>();
    out.put("kind", r.get("kind"));
    out.put("status", r.get("status"));
    out.put("problem", r.get("problem"));
    out.put("full_name", r.get("full_name"));
    out.put("username", r.get("username"));
    out.put("telegram_username", r.get("telegram_username"));
    out.put("awaiting_confirmation", "TELEGRAM_PENDING".equals(r.get("status")) && Boolean.TRUE.equals(r.get("claimed")));
    out.put("phone_status", r.get("phone_status"));
    out.put("link_expires_at", iso(r.get("token_expires_at")));
    out.put("expires_at", iso(r.get("expires_at")));
    out.put("bot_username", telegram.botUsername());
    var purpose = "MIGRATION".equals(r.get("kind")) ? Otp.Purpose.ACCOUNT_MIGRATION : Otp.Purpose.REGISTRATION;
    out.put("resend_in", otp.cooldown(purpose, Otp.Subject.registration(id)));
    db.rows(
            "select expires_at from auth_otp_challenges where registration_id=:id and consumed_at is null and invalidated_at is null order by created_at desc limit 1",
            "id", id)
        .stream()
        .findFirst()
        .ifPresent(c -> out.put("code_expires_at", iso(c.get("expires_at"))));
    return out;
  }
}
