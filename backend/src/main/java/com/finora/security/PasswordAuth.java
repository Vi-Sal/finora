package com.finora.security;

import com.finora.common.Db;
import com.finora.telegram.AdminAlerts;
import com.finora.telegram.TelegramIdentity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Native username and password sign-in (Finora 1.7). Generic failures, per-IP and per-username
 * limits, progressive delay and a temporary 15-minute restriction after repeated failures (never a
 * permanent lockout). A successful sign-in starts a new session (one device per user) and notifies
 * the user's own Telegram chat. Also: password change, recovery-code regeneration and phone removal
 * for the signed-in user.
 */
@RestController
public class PasswordAuth {
  private static final int MAX_FAILURES = 5;
  private final Db db;
  private final Passwords passwords;
  private final Tokens tokens;
  private final RateLimits limits;
  private final TelegramIdentity telegram;
  private final RecoveryCodes recovery;
  private final AdminAlerts alerts;

  public PasswordAuth(
      Db db, Passwords passwords, Tokens tokens, RateLimits limits, TelegramIdentity telegram,
      RecoveryCodes recovery, AdminAlerts alerts) {
    this.db = db;
    this.passwords = passwords;
    this.tokens = tokens;
    this.limits = limits;
    this.telegram = telegram;
    this.recovery = recovery;
    this.alerts = alerts;
  }

  public record Login(String username, String password, Boolean remember) {}

  public record PasswordChange(String current_password, String new_password, String confirm_password) {}

  public record Confirm(String password) {}

  @GetMapping("/api/v1/auth/options")
  public Map<String, Object> options() {
    return Map.of("password", true, "registration", true, "telegram_bot", telegram.botUsername());
  }

  // ------------------------------------------------------------------ sign in

  @PostMapping("/api/v1/auth/login")
  public Map<String, Object> login(@RequestBody Login body, HttpServletRequest req, HttpServletResponse res) {
    String n = Usernames.normalize(body.username());
    if (n.isEmpty() || body.password() == null || body.password().isEmpty() || body.password().length() > 1024)
      throw rejected();
    limits.hit("login:ip:" + RateLimits.ip(req), 30, 300);
    limits.hit("login:user:" + (n.length() > 64 ? n.substring(0, 64) : n), 20, 900);
    var rows = db.rows(
        """
        select id,status,password_hash,failed_logins,locked_until,auth_migration_required from users
        where normalized_username=:n or (normalized_username is null and lower(username)=:n)
        """,
        "n", n);
    if (rows.isEmpty()) {
      passwords.matches(body.password(), null); // same cost as a real check
      throw rejected();
    }
    var u = rows.getFirst();
    UUID id = (UUID) u.get("id");
    var locked = (Timestamp) u.get("locked_until");
    if (locked != null && locked.toInstant().isAfter(Instant.now())) {
      passwords.matches(body.password(), null);
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many failed attempts. Try again in 15 minutes or reset your password.");
    }
    String hash = (String) u.get("password_hash");
    if (!passwords.matches(body.password(), hash) || !"ACTIVE".equals(u.get("status"))) {
      int failures = ((Number) u.get("failed_logins")).intValue() + 1;
      db.run(
          """
          update users set failed_logins=:f,
            locked_until=case when :f>=:max then now()+interval '15 minutes' else locked_until end,updated_at=now() where id=:id
          """,
          "f", failures, "max", MAX_FAILURES, "id", id);
      delay(failures);
      throw rejected();
    }
    // Legacy BCrypt hashes are upgraded to Argon2id on a successful sign-in.
    if (passwords.legacy(hash) && !Boolean.TRUE.equals(u.get("auth_migration_required")))
      db.run("update users set password_hash=:h where id=:id", "h", passwords.hash(body.password()), "id", id);
    db.run("update users set failed_logins=0,locked_until=null,last_login=now(),updated_at=now() where id=:id", "id", id);
    db.audit(id, "SIGNED_IN", id);
    tokens.signIn(id, Boolean.TRUE.equals(body.remember()), req, res);
    alerts.signedIn(id, "Password");
    telegram.notify(id, "auth.signin", device(req.getHeader("User-Agent")));
    boolean migrate = Boolean.TRUE.equals(u.get("auth_migration_required"));
    return Map.of("migration_required", migrate, "must_change_password", migrate);
  }

  private static ResponseStatusException rejected() {
    return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Incorrect username or password.");
  }

  /** Progressive delay after repeated failures (bounded). */
  private static void delay(int failures) {
    try {
      Thread.sleep(Math.min(2000L, 250L * Math.max(0, failures - 1)));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** "Chrome on macOS" style summary of a User-Agent (no version numbers, no IP). */
  static String device(String ua) {
    if (ua == null || ua.isBlank()) return "Unknown device";
    String browser =
        ua.contains("Edg/") ? "Edge" : ua.contains("OPR/") ? "Opera" : ua.contains("Firefox/") ? "Firefox"
            : ua.contains("Chrome/") ? "Chrome" : ua.contains("Safari/") ? "Safari" : "Browser";
    String os =
        ua.contains("iPhone") || ua.contains("iPad") ? "iOS" : ua.contains("Android") ? "Android"
            : ua.contains("Mac OS X") ? "macOS" : ua.contains("Windows") ? "Windows" : ua.contains("Linux") ? "Linux" : "unknown OS";
    return browser + " on " + os;
  }

  // ------------------------------------------------------------------ signed-in account security

  private FinoraPrincipal principal() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !(auth.getPrincipal() instanceof FinoraPrincipal p)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    return p;
  }

  @PostMapping({"/api/v1/auth/change-password", "/api/v1/account/change-password"})
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  public void changePassword(@RequestBody PasswordChange body) {
    var p = principal();
    var u = db.row("select username,normalized_username,full_name,password_hash,auth_migration_required from users where id=:id for update", "id", p.id());
    if (Boolean.TRUE.equals(u.get("auth_migration_required")))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Finish upgrading your account first.");
    limits.hit("change-password:" + p.id(), 10, 3600);
    if (!passwords.matches(body.current_password(), (String) u.get("password_hash")))
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Your current password is incorrect.");
    passwords.validate(body.new_password(), body.confirm_password() == null ? body.new_password() : body.confirm_password(),
        Objects.toString(u.get("normalized_username"), Usernames.normalize((String) u.get("username"))), (String) u.get("full_name"));
    if (passwords.matches(body.new_password(), (String) u.get("password_hash")))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a password different from the current one.");
    db.run(
        "update users set password_hash=:h,password_changed_at=now(),must_change_password=false,updated_at=now() where id=:id",
        "h", passwords.hash(body.new_password()), "id", p.id());
    db.audit(p.id(), "PASSWORD_CHANGED", p.id());
    // A new password ends every other session; this device stays signed in.
    tokens.revokeAll(p.id(), p.sessionId(), "PASSWORD_CHANGED");
    telegram.notify(p.id(), "auth.password.changed");
  }

  @GetMapping("/api/v1/account/recovery-codes")
  public Map<String, Object> recoveryStatus() {
    return Map.of("remaining", recovery.remaining(principal().id()));
  }

  /** Requires the current password (recent authentication); old codes stop working. */
  @PostMapping("/api/v1/account/recovery-codes/generate")
  @Transactional
  public Map<String, Object> regenerate(@RequestBody Confirm body) {
    var p = principal();
    limits.hit("recovery-generate:" + p.id(), 5, 3600);
    String hash = (String) db.row("select password_hash from users where id=:id", "id", p.id()).get("password_hash");
    if (!passwords.matches(body.password(), hash))
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Your password is incorrect.");
    var codes = recovery.generate(p.id());
    db.audit(p.id(), "RECOVERY_CODES_GENERATED", p.id());
    telegram.notify(p.id(), "auth.recovery.generated");
    return Map.of("recovery_codes", codes);
  }

  @DeleteMapping("/api/v1/account/phone-number")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void removePhone() {
    var p = principal();
    db.run("update users set phone_number=null,phone_number_source=null,phone_number_shared_at=null,updated_at=now() where id=:id", "id", p.id());
    db.audit(p.id(), "PHONE_NUMBER_REMOVED", p.id());
  }

  /** Checks the password of the signed-in account, for sensitive actions. */
  public boolean verify(UUID id, String password) {
    var hash = db.rows("select password_hash from users where id=:id", "id", id).stream()
        .map(r -> (String) r.get("password_hash")).filter(Objects::nonNull).findFirst();
    return hash.isPresent() && passwords.matches(password, hash.get());
  }
}
