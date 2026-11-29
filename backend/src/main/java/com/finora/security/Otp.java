package com.finora.security;

import com.finora.common.Db;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Six-digit one-time codes delivered through Telegram, for REGISTRATION, PASSWORD_RESET,
 * ACCOUNT_MIGRATION and other purposes. Codes come from SecureRandom and are stored only as
 * HMAC-SHA256(server secret, challenge id, purpose, code). A new code invalidates the previous one;
 * resends have a cooldown and an hourly cap that resending cannot reset; each code allows a limited
 * number of attempts, is single-use and only valid for its purpose. Verification runs in its own
 * transaction so failed attempts always count, with the challenge row locked against concurrent
 * verification.
 */
@Service
public class Otp {
  public enum Purpose { REGISTRATION, PASSWORD_RESET, ACCOUNT_MIGRATION, TELEGRAM_RELINK, SENSITIVE_ACTION, ADMIN_LOGIN }

  /** Who a challenge belongs to: a user or a registration request. */
  public record Subject(UUID user, UUID registration) {
    public static Subject user(UUID id) {
      return new Subject(id, null);
    }

    public static Subject registration(UUID id) {
      return new Subject(null, id);
    }
  }

  public record Issued(UUID id, String code, Instant expiresAt) {}

  public enum Outcome { VERIFIED, INCORRECT, EXPIRED, TOO_MANY_ATTEMPTS }

  public record Result(Outcome outcome, UUID challenge, int attemptsLeft) {}

  private final Db db;
  private final AuthPolicy policy;
  private final TransactionTemplate separate;

  public Otp(Db db, AuthPolicy policy, PlatformTransactionManager tm) {
    this.db = db;
    this.policy = policy;
    this.separate = new TransactionTemplate(tm);
    separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  private static String where(Subject s) {
    return s.user() != null ? "user_id=:s" : "registration_id=:s";
  }

  private static UUID id(Subject s) {
    return s.user() != null ? s.user() : s.registration();
  }

  /** Seconds until another code may be sent (0 when allowed now). */
  public long cooldown(Purpose p, Subject s) {
    var rows =
        db.rows(
            "select extract(epoch from (created_at + make_interval(secs=>:c) - now())) left_s from auth_otp_challenges where "
                + where(s) + " and purpose=:p order by created_at desc limit 1",
            "s", id(s), "p", p.name(), "c", policy.otpCooldownSeconds);
    if (rows.isEmpty()) return 0;
    double left = ((Number) rows.getFirst().get("left_s")).doubleValue();
    return left > 0 ? (long) Math.ceil(left) : 0;
  }

  /**
   * Creates a new challenge (invalidating earlier ones) and returns the code for immediate delivery.
   * The caller sends it to the verified private Telegram chat and never stores or logs it.
   */
  public Issued issue(Purpose p, Subject s, String browserBinding) {
    long wait = cooldown(p, s);
    if (wait > 0)
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Please wait " + wait + " seconds before requesting another code.");
    long recent =
        ((Number)
                db.row(
                        "select count(*) n from auth_otp_challenges where " + where(s)
                            + " and purpose=:p and created_at > now() - interval '1 hour'",
                        "s", id(s), "p", p.name())
                    .get("n"))
            .longValue();
    if (recent >= policy.otpMaxSendsPerHour)
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes requested. Try again in an hour.");
    db.run(
        "update auth_otp_challenges set invalidated_at=now() where " + where(s)
            + " and purpose=:p and consumed_at is null and invalidated_at is null",
        "s", id(s), "p", p.name());
    UUID challenge = UUID.randomUUID();
    String code = AuthPolicy.digits(6);
    Instant expires = Instant.now().plusSeconds(policy.otpTtlSeconds);
    db.run(
        """
        insert into auth_otp_challenges(id,purpose,user_id,registration_id,otp_hash,expires_at,browser_binding_hash)
        values(:id,:p,:u,:r,:h,:e,:b)
        """,
        "id", challenge, "p", p.name(), "u", s.user(), "r", s.registration(),
        "h", hash(challenge, p, code), "e", Timestamp.from(expires),
        "b", browserBinding == null ? null : policy.digest("browser", browserBinding));
    return new Issued(challenge, code, expires);
  }

  String hash(UUID challenge, Purpose p, String code) {
    return policy.digest("otp", challenge + ":" + p.name() + ":" + code);
  }

  /** Checks a code against the newest open challenge; attempts are recorded even on failure. */
  public Result verify(Purpose p, Subject s, String code, String browserBinding) {
    if (code == null || !code.matches("\\d{6}"))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the 6-digit code.");
    return separate.execute(
        tx -> {
          var rows =
              db.rows(
                  "select id,otp_hash,attempt_count,expires_at<now() expired,browser_binding_hash from auth_otp_challenges where "
                      + where(s) + " and purpose=:p and consumed_at is null and invalidated_at is null"
                      + " order by created_at desc limit 1 for update",
                  "s", id(s), "p", p.name());
          if (rows.isEmpty()) return new Result(Outcome.EXPIRED, null, 0);
          var c = rows.getFirst();
          UUID challenge = (UUID) c.get("id");
          if (Boolean.TRUE.equals(c.get("expired"))) return new Result(Outcome.EXPIRED, challenge, 0);
          if (c.get("browser_binding_hash") != null
              && !AuthPolicy.same((String) c.get("browser_binding_hash"), policy.digest("browser", String.valueOf(browserBinding))))
            return new Result(Outcome.EXPIRED, challenge, 0);
          int attempts = ((Number) c.get("attempt_count")).intValue();
          if (attempts >= policy.otpMaxAttempts) return new Result(Outcome.TOO_MANY_ATTEMPTS, challenge, 0);
          if (AuthPolicy.same((String) c.get("otp_hash"), hash(challenge, p, code))) {
            int n = db.run(
                "update auth_otp_challenges set consumed_at=now(),attempt_count=attempt_count+1 where id=:id and consumed_at is null",
                "id", challenge);
            return n == 1 ? new Result(Outcome.VERIFIED, challenge, 0) : new Result(Outcome.EXPIRED, challenge, 0);
          }
          db.run("update auth_otp_challenges set attempt_count=attempt_count+1 where id=:id", "id", challenge);
          int left = policy.otpMaxAttempts - attempts - 1;
          if (left <= 0) {
            db.run("update auth_otp_challenges set invalidated_at=now() where id=:id", "id", challenge);
            return new Result(Outcome.TOO_MANY_ATTEMPTS, challenge, 0);
          }
          return new Result(Outcome.INCORRECT, challenge, left);
        });
  }

  /** Throws the user-facing error for a failed verification. */
  public static void require(Result r) {
    switch (r.outcome()) {
      case VERIFIED -> {}
      case INCORRECT -> throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
          "That code is incorrect. " + r.attemptsLeft() + (r.attemptsLeft() == 1 ? " attempt" : " attempts") + " left.");
      case EXPIRED -> throw new ResponseStatusException(HttpStatus.GONE, "This code has expired. Request a new one.");
      case TOO_MANY_ATTEMPTS -> throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many incorrect attempts. Request a new code.");
    }
  }

  public void invalidateAll(Purpose p, Subject s) {
    db.run(
        "update auth_otp_challenges set invalidated_at=now() where " + where(s)
            + " and purpose=:p and consumed_at is null and invalidated_at is null",
        "s", id(s), "p", p.name());
  }
}
