package com.finora.security;

import com.finora.admin.AdminAudit;
import com.finora.common.Db;
import com.finora.telegram.AdminAlerts;
import com.finora.telegram.TelegramIdentity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Administrator two-step sign-in and step-up verification (Finora 1.8).
 *
 * <pre>
 * POST /auth/login (password ok, role ADMIN) → no session; a 6-digit code goes to the admin's
 *   verified private Telegram chat, bound to this browser by the HttpOnly FINORA_ADMIN_PRE cookie
 * POST /auth/admin/verify {code}  → session created (never "remember me"), marked admin-verified
 * POST /admin/step-up/send, /admin/step-up/verify {code} → recent verification for sensitive actions
 * </pre>
 *
 * Until the code is verified the administrator holds no session and no permissions.
 */
@RestController
public class AdminLogin {
  public static final String PRE = "FINORA_ADMIN_PRE";
  private final Db db;
  private final Otp otp;
  private final AuthPolicy policy;
  private final AuthCookies cookies;
  private final TelegramIdentity telegram;
  private final Tokens tokens;
  private final RateLimits limits;
  private final AdminAudit audit;
  private final AdminAlerts alerts;
  private final int stepUpSeconds;

  public AdminLogin(
      Db db, Otp otp, AuthPolicy policy, AuthCookies cookies, TelegramIdentity telegram, Tokens tokens,
      RateLimits limits, AdminAudit audit, AdminAlerts alerts,
      @org.springframework.beans.factory.annotation.Value("${FINORA_ADMIN_STEP_UP_TTL_SECONDS:300}") int stepUpSeconds) {
    this.db = db;
    this.otp = otp;
    this.policy = policy;
    this.cookies = cookies;
    this.telegram = telegram;
    this.tokens = tokens;
    this.limits = limits;
    this.audit = audit;
    this.alerts = alerts;
    this.stepUpSeconds = Math.max(60, stepUpSeconds);
  }

  public record Code(String code) {}

  /** Called by the password step for an ADMIN account: sends the code, creates no session. */
  Map<String, Object> challenge(UUID admin, HttpServletRequest req, HttpServletResponse res) {
    var chat = telegram.verifiedChat(admin);
    if (chat.isEmpty())
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "The administrator's Telegram account isn't connected, so the sign-in code can't be sent.");
    String binding = AuthPolicy.token(32);
    cookies.set(res, PRE, binding, Duration.ofSeconds(policy.otpTtlSeconds));
    send(admin, binding, chat.get());
    return Map.of("admin_otp_required", true, "resend_in", policy.otpCooldownSeconds);
  }

  private void send(UUID admin, String binding, long chat) {
    var issued = otp.issue(Otp.Purpose.ADMIN_LOGIN, Otp.Subject.user(admin), binding);
    String name = (String) db.row("select full_name from users where id=:u", "u", admin).get("full_name");
    if (!telegram.deliverCode(chat, telegram.language(admin), name, issued.code(), false))
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "We couldn't deliver the sign-in code through Telegram. Try again shortly.");
  }

  private UUID pending(HttpServletRequest req) {
    String binding = AuthCookies.read(req, PRE);
    if (binding == null) throw new ResponseStatusException(HttpStatus.GONE, "Your sign-in has expired. Sign in again.");
    return db.rows(
            """
            select user_id from auth_otp_challenges where purpose='ADMIN_LOGIN' and browser_binding_hash=:b
              and consumed_at is null and invalidated_at is null order by created_at desc limit 1
            """,
            "b", policy.digest("browser", binding))
        .stream()
        .map(r -> (UUID) r.get("user_id"))
        .findFirst()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.GONE, "Your sign-in has expired. Sign in again."));
  }

  @PostMapping("/api/v1/auth/admin/resend")
  public Map<String, Object> resend(HttpServletRequest req) {
    limits.hit("admin-otp:ip:" + RateLimits.ip(req), 10, 3600);
    UUID admin = pending(req);
    send(admin, AuthCookies.read(req, PRE), telegram.verifiedChat(admin).orElseThrow());
    return Map.of("resend_in", policy.otpCooldownSeconds);
  }

  @PostMapping("/api/v1/auth/admin/verify")
  @Transactional
  public Map<String, Object> verify(@RequestBody Code body, HttpServletRequest req, HttpServletResponse res) {
    limits.hit("admin-otp:ip:" + RateLimits.ip(req), 20, 3600);
    UUID admin = pending(req);
    var result = otp.verify(Otp.Purpose.ADMIN_LOGIN, Otp.Subject.user(admin), body.code() == null ? null : body.code().strip(),
        AuthCookies.read(req, PRE));
    if (result.outcome() != Otp.Outcome.VERIFIED) audit.failure("ADMIN_LOGIN_FAILED", "AUTH", admin, null, "FAILURE");
    Otp.require(result);
    // Never "remember me" for the administrator.
    UUID sid = tokens.signIn(admin, false, req, res);
    db.run("update auth_sessions set admin_verified_at=now(),step_up_at=now() where id=:s", "s", sid);
    db.run("update users set last_login=now() where id=:u", "u", admin);
    db.audit(admin, "SIGNED_IN", admin);
    audit.write(new AdminAudit.Entry(admin, null, "ADMIN_LOGIN_SUCCESS", "AUTH", "SESSION", null, null, null, null, "SUCCESS"));
    alerts.signedIn(admin, "Administrator (password + Telegram code)");
    telegram.notify(admin, "auth.signin", "Administrator console");
    cookies.clear(res, PRE);
    return Map.of("status", "VERIFIED", "default_route", "/admin/dashboard");
  }

  // ------------------------------------------------------------------ step-up

  static FinoraPrincipal admin() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof FinoraPrincipal p && p.admin()) return p;
    throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  }

  @PostMapping("/api/v1/admin/step-up/send")
  public Map<String, Object> stepUpSend() {
    var p = admin();
    limits.hit("admin-stepup:" + p.id(), 10, 3600);
    var chat = telegram.verifiedChat(p.id())
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Telegram isn't connected."));
    var issued = otp.issue(Otp.Purpose.SENSITIVE_ACTION, Otp.Subject.user(p.id()), null);
    String name = (String) db.row("select full_name from users where id=:u", "u", p.id()).get("full_name");
    if (!telegram.deliverCode(chat, telegram.language(p.id()), name, issued.code(), false))
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "We couldn't deliver the code through Telegram.");
    return Map.of("resend_in", policy.otpCooldownSeconds);
  }

  @PostMapping("/api/v1/admin/step-up/verify")
  public Map<String, Object> stepUpVerify(@RequestBody Code body) {
    var p = admin();
    Otp.require(otp.verify(Otp.Purpose.SENSITIVE_ACTION, Otp.Subject.user(p.id()), body.code() == null ? null : body.code().strip(), null));
    db.run("update auth_sessions set step_up_at=now() where id=:s", "s", p.sessionId());
    audit.write(new AdminAudit.Entry(p.id(), null, "ADMIN_OTP_VERIFIED", "AUTH", "SESSION", null, null, null, null, "SUCCESS"));
    return Map.of("status", "VERIFIED", "valid_for_seconds", stepUpSeconds);
  }

  /** Sensitive admin actions need a Telegram code verified within the last few minutes. */
  public void requireStepUp() {
    var p = admin();
    boolean recent = !db.rows(
            "select 1 from auth_sessions where id=:s and step_up_at>now()-make_interval(secs=>:t)",
            "s", p.sessionId(), "t", stepUpSeconds)
        .isEmpty();
    if (!recent) {
      var ex = new ResponseStatusException(HttpStatus.FORBIDDEN, "Confirm this action with the code we send to your Telegram.");
      ex.getBody().setProperty("code", "STEP_UP_REQUIRED");
      throw ex;
    }
  }
}
