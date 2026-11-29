package com.finora.security;

import com.finora.common.Db;
import com.finora.telegram.TelegramIdentity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Forgotten password through Telegram (username → code in the private chat → new password) or a
 * backup recovery code. Answers never reveal whether a username exists. A verified code or
 * recovery code yields a short-lived, single-use reset authorization in an HttpOnly cookie bound
 * to this browser; completing the reset revokes every session and does not sign in.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class Recovery {
  private static final String GENERIC =
      "If that username exists and has Telegram connected, we sent a code to its Telegram chat.";

  private final Db db;
  private final AuthPolicy policy;
  private final Passwords passwords;
  private final Otp otp;
  private final RateLimits limits;
  private final AuthCookies cookies;
  private final TelegramIdentity telegram;
  private final Tokens tokens;
  private final RecoveryCodes recovery;

  public Recovery(
      Db db, AuthPolicy policy, Passwords passwords, Otp otp, RateLimits limits, AuthCookies cookies,
      TelegramIdentity telegram, Tokens tokens, RecoveryCodes recovery) {
    this.db = db;
    this.policy = policy;
    this.passwords = passwords;
    this.otp = otp;
    this.limits = limits;
    this.cookies = cookies;
    this.telegram = telegram;
    this.tokens = tokens;
    this.recovery = recovery;
  }

  public record Username(String username) {}

  public record Verify(String username, String code) {}

  public record Redeem(String username, String recovery_code) {}

  public record NewPassword(String password, String confirm_password) {}

  private Optional<Map<String, Object>> account(String username) {
    String n = Usernames.normalize(username);
    if (n.isEmpty() || n.length() > 64) return Optional.empty();
    return db.rows(
            "select id,username,normalized_username,full_name from users where status='ACTIVE' and (normalized_username=:n or lower(username)=:n)",
            "n", n)
        .stream()
        .findFirst();
  }

  // ------------------------------------------------------------------ request a code

  @PostMapping({"/forgot-password", "/reset-password/resend-otp"})
  @Transactional
  public Map<String, Object> forgot(@RequestBody Username body, HttpServletRequest req, HttpServletResponse res) {
    limits.hit("forgot:ip:" + RateLimits.ip(req), 10, 3600);
    limits.hit("forgot:user:" + Usernames.normalize(body.username()), 6, 3600);
    String binding = Optional.ofNullable(AuthCookies.read(req, AuthCookies.RESET)).orElse(AuthPolicy.token(32));
    cookies.set(res, AuthCookies.RESET, binding, Duration.ofMinutes(30));
    account(body.username())
        .ifPresent(
            u -> {
              UUID user = (UUID) u.get("id");
              var chat = telegram.verifiedChat(user);
              if (chat.isEmpty()) return;
              try {
                var issued = otp.issue(Otp.Purpose.PASSWORD_RESET, Otp.Subject.user(user), binding);
                telegram.deliverCode(chat.get(), telegram.language(user), (String) u.get("full_name"), issued.code(), true);
              } catch (ResponseStatusException e) {
                // Cooldown/limits are not revealed: the answer is the same for every username.
              }
            });
    return Map.of("message", GENERIC, "resend_in", policy.otpCooldownSeconds);
  }

  // ------------------------------------------------------------------ prove it

  @PostMapping("/reset-password/verify")
  public Map<String, Object> verify(@RequestBody Verify body, HttpServletRequest req, HttpServletResponse res) {
    limits.hit("reset-verify:ip:" + RateLimits.ip(req), 30, 3600);
    String binding = AuthCookies.read(req, AuthCookies.RESET);
    var u = account(body.username());
    if (u.isEmpty() || binding == null)
      throw new ResponseStatusException(HttpStatus.GONE, "This code has expired. Request a new one.");
    UUID user = (UUID) u.get().get("id");
    var result = otp.verify(Otp.Purpose.PASSWORD_RESET, Otp.Subject.user(user), body.code() == null ? null : body.code().strip(), binding);
    Otp.require(result);
    authorize(user, result.challenge(), res);
    return Map.of("status", "VERIFIED");
  }

  @PostMapping("/recovery-codes/redeem")
  @Transactional
  public Map<String, Object> redeem(@RequestBody Redeem body, HttpServletRequest req, HttpServletResponse res) {
    limits.hit("recovery:ip:" + RateLimits.ip(req), 5, 3600);
    limits.hit("recovery:user:" + Usernames.normalize(body.username()), 5, 3600);
    var u = account(body.username());
    if (u.isEmpty() || !recovery.redeem((UUID) u.get().get("id"), body.recovery_code()))
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "That username and recovery code don't match.");
    UUID user = (UUID) u.get().get("id");
    // A consumed placeholder challenge carries the reset authorization.
    UUID challenge = db.insert(
        "insert into auth_otp_challenges(purpose,user_id,otp_hash,expires_at,consumed_at) values('PASSWORD_RESET',:u,:h,now(),now()) returning id",
        "u", user, "h", policy.digest("unused", AuthPolicy.token(16)));
    authorize(user, challenge, res);
    db.audit(user, "RECOVERY_CODE_USED", user);
    telegram.notify(user, "auth.recovery.used");
    return Map.of("status", "VERIFIED", "recovery_codes_left", recovery.remaining(user));
  }

  private void authorize(UUID user, UUID challenge, HttpServletResponse res) {
    String token = AuthPolicy.token(32);
    db.run(
        "update auth_otp_challenges set reset_token_hash=:h,reset_token_expires_at=now()+make_interval(secs=>:s) where id=:id and user_id=:u",
        "h", policy.digest("reset", token), "s", policy.resetTokenTtlSeconds, "id", challenge, "u", user);
    cookies.set(res, AuthCookies.RESET_AUTH, token, Duration.ofSeconds(policy.resetTokenTtlSeconds));
  }

  // ------------------------------------------------------------------ set the new password

  @PostMapping("/reset-password/complete")
  @Transactional
  public Map<String, Object> complete(@RequestBody NewPassword body, HttpServletRequest req, HttpServletResponse res) {
    String token = AuthCookies.read(req, AuthCookies.RESET_AUTH);
    if (token == null) throw new ResponseStatusException(HttpStatus.GONE, "Your reset session has expired. Start again.");
    var rows = db.rows(
        "select c.id,c.user_id,u.normalized_username,u.username,u.full_name from auth_otp_challenges c join users u on u.id=c.user_id"
            + " where c.reset_token_hash=:h and c.reset_token_expires_at>now() and c.purpose='PASSWORD_RESET' for update of c",
        "h", policy.digest("reset", token));
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.GONE, "Your reset session has expired. Start again.");
    var r = rows.getFirst();
    UUID user = (UUID) r.get("user_id");
    passwords.validate(body.password(), body.confirm_password(),
        Objects.toString(r.get("normalized_username"), Usernames.normalize((String) r.get("username"))), (String) r.get("full_name"));
    db.lock(user);
    db.run(
        "update users set password_hash=:h,password_changed_at=now(),must_change_password=false,failed_logins=0,locked_until=null,updated_at=now() where id=:u",
        "h", passwords.hash(body.password()), "u", user);
    // Single use: this and every other reset authorization and pending code of the user end now.
    db.run("update auth_otp_challenges set reset_token_expires_at=now(),invalidated_at=coalesce(invalidated_at,now()) where user_id=:u and purpose='PASSWORD_RESET'", "u", user);
    tokens.revokeAll(user, null, "PASSWORD_RESET");
    db.audit(user, "PASSWORD_RESET", user);
    telegram.notify(user, "auth.password.reset");
    cookies.clear(res, AuthCookies.RESET_AUTH);
    cookies.clear(res, AuthCookies.RESET);
    tokens.clear(res);
    return Map.of("status", "PASSWORD_RESET", "message", "Your password was changed. Sign in with your new password.");
  }
}
