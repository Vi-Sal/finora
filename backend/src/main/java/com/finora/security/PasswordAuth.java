package com.finora.security;

import com.finora.common.Db;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Username/password accounts. Sign-up emails a one-time password; signing in with it forces a
 * password change before any financial endpoint is reachable (see {@link PasswordChangeGate}).
 */
@RestController
@RequestMapping("/api/v1/auth")
public class PasswordAuth {
  private static final Logger log = LoggerFactory.getLogger(PasswordAuth.class);
  private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";
  private static final int MAX_FAILURES = 5;
  private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(12);
  // Compared against when no account matches so response time does not reveal accounts.
  private static final String DUMMY_HASH = ENCODER.encode("finora-timing-equaliser");

  private final Db db;
  private final Identity identity;
  private final ObjectProvider<JavaMailSender> mail;
  private final ObjectProvider<ClientRegistrationRepository> google;
  private final String mailFrom, mailUser, baseUrl;
  private final SecureRandom random = new SecureRandom();
  private final Tokens tokens;
  private final com.finora.telegram.AdminAlerts alerts;

  public PasswordAuth(
      Db db,
      Identity identity,
      ObjectProvider<JavaMailSender> mail,
      ObjectProvider<ClientRegistrationRepository> google,
      Tokens tokens,
      com.finora.telegram.AdminAlerts alerts,
      @Value("${spring.mail.username:}") String mailUser,
      @Value("${finora.mail-from:}") String mailFrom,
      @Value("${APP_BASE_URL:http://localhost:8080}") String baseUrl) {
    this.db = db;
    this.identity = identity;
    this.mail = mail;
    this.google = google;
    this.tokens = tokens;
    this.alerts = alerts;
    this.mailUser = mailUser;
    this.mailFrom = mailFrom.isBlank() ? mailUser : mailFrom;
    this.baseUrl = baseUrl.replaceAll("/+$", "");
  }

  public record Registration(
      @NotBlank @Size(max = 160) String full_name,
      @NotBlank
          @Pattern(
              regexp = "[A-Za-z0-9._-]{3,40}",
              message = "Use 3–40 letters, numbers, dots, dashes or underscores")
          String username,
      @NotBlank @Email(message = "Enter a valid email address") @Size(max = 254) String email) {}

  public record Login(
      @NotBlank String identifier, @NotBlank @Size(max = 128) String password, Boolean remember) {}

  /** current_password is required except for the forced change right after a one-time-password sign-in. */
  public record PasswordChange(
      @Size(max = 128) String current_password,
      @NotBlank @Size(max = 128) String new_password) {}

  public record Reset(@NotBlank @Email String email) {}

  private boolean mailEnabled() {
    return !mailUser.isBlank() && mail.getIfAvailable() != null;
  }

  @GetMapping("/options")
  public Map<String, Object> options() {
    return Map.of(
        "google", google.getIfAvailable() != null, "password", true, "email", mailEnabled());
  }

  // ---------------------------------------------------------------- registration

  @PostMapping("/register")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public Map<String, String> register(@Valid @RequestBody Registration r) {
    if (!mailEnabled())
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "Email delivery is not configured, so a one-time password cannot be sent.");
    String username = r.username().strip(), email = r.email().strip();
    boolean taken =
        !db.rows(
                "select id from users where username is not null and (lower(username)=lower(:n) or"
                    + " lower(email)=lower(:e)) limit 1",
                "n",
                username,
                "e",
                email)
            .isEmpty();
    if (taken)
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "That username or email is already registered.");
    String otp = oneTimePassword();
    UUID id =
        db.insert(
            """
            insert into users(username,email,full_name,otp_hash,otp_expires_at,must_change_password)
            values(:n,:e,:f,:h,now()+interval '24 hours',true) returning id
            """,
            "n",
            username,
            "e",
            email,
            "f",
            r.full_name().strip(),
            "h",
            ENCODER.encode(otp));
    identity.seedDefaults(id);
    db.audit(id, "ACCOUNT_REGISTERED", id);
    alerts.accountCreated(id, "Sign-up (password)");
    // Sent last: a delivery failure rolls the whole registration back.
    send(
        email,
        "Your Finora one-time password",
        """
        Hi %s,

        Your Finora account is ready.

        Username: %s
        One-time password: %s

        Sign in at %s within 24 hours. You will be asked to choose your own password straight away.

        If you did not create this account, you can ignore this email.
        """
            .formatted(r.full_name().strip(), username, otp, baseUrl));
    return Map.of("message", "Check your email for a one-time password.");
  }

  // ---------------------------------------------------------------- sign-in

  @PostMapping("/login")
  public Map<String, Object> login(
      @Valid @RequestBody Login body, HttpServletRequest req, HttpServletResponse res) {
    var rows =
        db.rows(
            """
            select id,username,status,password_hash,otp_hash,otp_expires_at,must_change_password,locked_until
            from users where username is not null and (lower(username)=lower(:i) or lower(email)=lower(:i))
            """,
            "i",
            body.identifier().strip());
    if (rows.isEmpty()) {
      ENCODER.matches(body.password(), DUMMY_HASH);
      throw rejected();
    }
    var u = rows.getFirst();
    UUID id = (UUID) u.get("id");
    var locked = (Timestamp) u.get("locked_until");
    if (locked != null && locked.toInstant().isAfter(Instant.now()))
      throw new ResponseStatusException(
          HttpStatus.TOO_MANY_REQUESTS, "Too many failed attempts. Try again in 15 minutes.");
    String hash = (String) u.get("password_hash"), otpHash = (String) u.get("otp_hash");
    var otpExpiry = (Timestamp) u.get("otp_expires_at");
    boolean password = hash != null && ENCODER.matches(body.password(), hash);
    boolean otp =
        !password
            && otpHash != null
            && otpExpiry != null
            && otpExpiry.toInstant().isAfter(Instant.now())
            && ENCODER.matches(body.password(), otpHash);
    if ((!password && !otp) || !"ACTIVE".equals(u.get("status"))) {
      db.run(
          """
          update users set failed_logins=failed_logins+1,
            locked_until=case when failed_logins+1>=:max then now()+interval '15 minutes' else locked_until end,
            updated_at=now() where id=:id
          """,
          "max",
          MAX_FAILURES,
          "id",
          id);
      throw rejected();
    }
    boolean mustChange = otp || Boolean.TRUE.equals(u.get("must_change_password"));
    db.run(
        "update users set failed_logins=0,locked_until=null,last_login=now(),"
            + "must_change_password=:m,updated_at=now() where id=:id",
        "m",
        mustChange,
        "id",
        id);
    db.audit(id, "SIGNED_IN", id);
    // One active device: this sign-in revokes every other session of the user.
    tokens.signIn(id, Boolean.TRUE.equals(body.remember()), req, res);
    alerts.signedIn(id, otp ? "One-time password" : "Password");
    return Map.of("must_change_password", mustChange);
  }

  private static ResponseStatusException rejected() {
    return new ResponseStatusException(
        HttpStatus.UNAUTHORIZED, "Incorrect username or password.");
  }

  // ---------------------------------------------------------------- password change

  @PostMapping("/change-password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  public void changePassword(
      @Valid @RequestBody PasswordChange body, HttpServletRequest req, HttpServletResponse res) {
    if (!(SecurityContextHolder.getContext().getAuthentication().getPrincipal()
        instanceof FinoraPrincipal p))
      throw new ResponseStatusException(
          HttpStatus.UNPROCESSABLE_ENTITY, "Google accounts do not use a Finora password.");
    var u =
        db.row(
            "select username,email,password_hash,otp_hash,otp_expires_at from users where id=:id"
                + " for update",
            "id",
            p.id());
    String hash = (String) u.get("password_hash"), otpHash = (String) u.get("otp_hash");
    var otpExpiry = (Timestamp) u.get("otp_expires_at");
    String given = Objects.toString(body.current_password(), "");
    // The forced change comes straight after signing in with the one-time password, which already
    // proved who the user is, so it is not asked for a second time. A voluntary change (Settings)
    // still requires the current password.
    boolean forced = p.mustChangePassword();
    boolean current =
        forced
            || (hash != null && ENCODER.matches(given, hash))
            || (otpHash != null
                && otpExpiry != null
                && otpExpiry.toInstant().isAfter(Instant.now())
                && ENCODER.matches(given, otpHash));
    if (!current)
      throw new ResponseStatusException(
          HttpStatus.UNPROCESSABLE_ENTITY, "Your current or one-time password is incorrect.");
    validatePolicy(body.new_password(), given, (String) u.get("username"), (String) u.get("email"));
    Db.require(
        (otpHash == null || !ENCODER.matches(body.new_password(), otpHash))
            && (hash == null || !ENCODER.matches(body.new_password(), hash)),
        "Choose a password different from the current one.");
    db.run(
        """
        update users set password_hash=:h,otp_hash=null,otp_expires_at=null,must_change_password=false,
          password_changed_at=now(),updated_at=now() where id=:id
        """,
        "h",
        ENCODER.encode(body.new_password()),
        "id",
        p.id());
    db.audit(p.id(), "PASSWORD_CHANGED", p.id());
    // A new password ends every other device session; this device stays signed in.
    tokens.revokeAll(p.id(), p.sessionId(), "PASSWORD_CHANGED");
  }

  static void validatePolicy(String next, String current, String username, String email) {
    Db.require(
        next.length() >= 10 && next.length() <= 64,
        "Use a password of 10 to 64 characters.");
    Db.require(
        next.chars().anyMatch(Character::isLetter) && next.chars().anyMatch(Character::isDigit),
        "Use at least one letter and one number.");
    Db.require(!next.equals(current), "Choose a password different from the current one.");
    String lower = next.toLowerCase(Locale.ROOT);
    Db.require(
        !lower.contains(username.toLowerCase(Locale.ROOT))
            && !lower.equals(email.toLowerCase(Locale.ROOT)),
        "Your password must not contain your username or email.");
  }

  /** Checks the password of the signed-in password account, for sensitive actions. */
  public boolean verify(UUID id, String password) {
    if (password == null) return false;
    var hash =
        db.rows("select password_hash from users where id=:id", "id", id).stream()
            .map(r -> (String) r.get("password_hash"))
            .filter(Objects::nonNull)
            .findFirst();
    return hash.isPresent() && ENCODER.matches(password, hash.get());
  }

  // ---------------------------------------------------------------- forgotten password

  /**
   * Emails a 30-minute one-time password. The existing password keeps working until it is changed,
   * so a stranger requesting a reset cannot lock anyone out. Always answers the same way.
   */
  @PostMapping("/password-reset")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, String> reset(@Valid @RequestBody Reset body) {
    var rows =
        db.rows(
            "select id,username,full_name,email from users where username is not null and"
                + " status='ACTIVE' and lower(email)=lower(:e)",
            "e",
            body.email().strip());
    if (!rows.isEmpty() && mailEnabled()) {
      var u = rows.getFirst();
      String otp = oneTimePassword();
      db.run(
          "update users set otp_hash=:h,otp_expires_at=now()+interval '30 minutes',updated_at=now()"
              + " where id=:id",
          "h",
          ENCODER.encode(otp),
          "id",
          u.get("id"));
      try {
        send(
            (String) u.get("email"),
            "Your Finora password reset",
            """
            Hi %s,

            Use this one-time password to sign in to Finora as %s within 30 minutes:

            %s

            You will be asked to choose a new password. Your current password keeps working if you did not request this.
            """
                .formatted(u.get("full_name"), u.get("username"), otp));
      } catch (ResponseStatusException ex) {
        log.warn("Password reset email could not be delivered");
      }
    }
    return Map.of(
        "message", "If that email belongs to a Finora account, a one-time password is on its way.");
  }

  // ---------------------------------------------------------------- helpers

  private String oneTimePassword() {
    var sb = new StringBuilder();
    for (int i = 0; i < 10; i++) sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
    return sb.toString();
  }

  private void send(String to, String subject, String body) {
    var message = new SimpleMailMessage();
    message.setFrom(mailFrom);
    message.setTo(to);
    message.setSubject(subject);
    message.setText(body);
    try {
      mail.getObject().send(message);
    } catch (RuntimeException ex) {
      log.warn("Email delivery failed: {}", ex.getClass().getSimpleName());
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "The email could not be sent. Try again shortly.");
    }
  }
}
