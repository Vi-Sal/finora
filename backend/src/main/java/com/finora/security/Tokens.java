package com.finora.security;

import com.finora.common.Db;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * JWT access and refresh tokens delivered only in HttpOnly cookies.
 *
 * <ul>
 *   <li>Access JWT ({@code FINORA_ACCESS}, path {@code /}, 15 minutes): HS256, claims iss, aud,
 *       sub (user id), sid (device session), typ=access, jti, iat, exp.
 *   <li>Refresh JWT ({@code FINORA_REFRESH}, path {@code /api/v1/auth}, SameSite=Strict, 30 days
 *       with "keep me signed in", otherwise a browser-session cookie with a 12-hour server limit).
 *       Only its SHA-256 hash is stored, and every use rotates it.
 *   <li>Each request checks the {@code auth_sessions} row named by sid, so revocation is
 *       immediate. Signing in revokes every other device of the user (one active device).
 *   <li>Presenting an already-rotated refresh token outside a 60-second race window is treated as
 *       theft: every session of that user is revoked.
 * </ul>
 */
@Service
public class Tokens {
  public static final String ACCESS = "FINORA_ACCESS", REFRESH = "FINORA_REFRESH";
  static final String REFRESH_PATH = "/api/v1/auth";
  static final String ISSUER = "finora", AUDIENCE = "finora-web";
  static final int RACE_SECONDS = 60;
  static final Duration SHORT_REFRESH = Duration.ofHours(12);
  private static final Logger log = LoggerFactory.getLogger(Tokens.class);

  private final Db db;
  private final JwtEncoder encoder;
  private final JwtDecoder decoder;
  private final boolean secure;
  private final Duration accessTtl, refreshTtl;
  private final int adminIdleMinutes, adminMaxHours;

  public Tokens(
      Db db,
      Environment env,
      @Value("${finora.jwt.secret:}") String secret,
      @Value("${finora.jwt.access-minutes:15}") long accessMinutes,
      @Value("${finora.jwt.refresh-days:30}") long refreshDays,
      @Value("${server.servlet.session.cookie.secure:true}") boolean secure,
      @Value("${FINORA_ADMIN_SESSION_IDLE_MINUTES:15}") int adminIdleMinutes,
      @Value("${FINORA_ADMIN_SESSION_MAX_HOURS:8}") int adminMaxHours) {
    this.db = db;
    this.adminIdleMinutes = Math.max(5, adminIdleMinutes);
    this.adminMaxHours = Math.max(1, adminMaxHours);
    this.secure = secure;
    this.accessTtl = Duration.ofMinutes(accessMinutes);
    this.refreshTtl = Duration.ofDays(refreshDays);
    byte[] key = secret.getBytes(StandardCharsets.UTF_8);
    if (key.length < 32) {
      if (Arrays.asList(env.getActiveProfiles()).contains("prod"))
        throw new IllegalStateException("JWT_SECRET must be at least 32 bytes in production");
      log.warn("JWT_SECRET is not set; using a random key, so sign-ins end on restart");
      key = new byte[32];
      new SecureRandom().nextBytes(key);
    }
    var spec = new SecretKeySpec(key, "HmacSHA256");
    this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(spec));
    var nimbus = NimbusJwtDecoder.withSecretKey(spec).macAlgorithm(MacAlgorithm.HS256).build();
    nimbus.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer(ISSUER),
            jwt ->
                jwt.getAudience() != null && jwt.getAudience().contains(AUDIENCE)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "wrong audience", null))));
    this.decoder = nimbus;
  }

  public record Session(UUID user, UUID sessionId) {}

  // ------------------------------------------------------------------ sign-in

  /**
   * Opens a device session, revokes every other session of the user, and sets both cookies.
   */
  @Transactional
  public UUID signIn(UUID user, boolean remember, HttpServletRequest req, HttpServletResponse res) {
    db.lock(user);
    int ended =
        db.run(
            "update auth_sessions set revoked_at=now(),revoke_reason='SIGNED_IN_ELSEWHERE'"
                + " where user_id=:u and revoked_at is null",
            "u",
            user);
    Duration life = remember ? refreshTtl : SHORT_REFRESH;
    UUID sid =
        db.insert(
            """
            insert into auth_sessions(user_id,refresh_hash,remember,user_agent,ip_address,expires_at)
            values(:u,'pending',:r,:ua,:ip,now()+make_interval(secs=>:s)) returning id
            """,
            "u",
            user,
            "r",
            remember,
            "ua",
            truncate(req.getHeader("User-Agent"), 255),
            "ip",
            truncate(req.getRemoteAddr(), 64),
            "s",
            (double) life.toSeconds());
    String refresh = jwt(user, sid, "refresh", life);
    db.run(
        "update auth_sessions set refresh_hash=:h where id=:id", "h", sha256(refresh), "id", sid);
    writeAccess(res, jwt(user, sid, "access", accessTtl));
    writeRefresh(res, refresh, remember ? life : null);
    if (ended > 0) db.audit(user, "OTHER_DEVICES_SIGNED_OUT", sid);
    return sid;
  }

  // ------------------------------------------------------------------ per-request check

  /** Verifies the access cookie and that its device session is still live. */
  public Optional<FinoraPrincipal> authenticate(HttpServletRequest req) {
    var token = cookie(req, ACCESS);
    if (token.isEmpty()) return Optional.empty();
    Jwt jwt;
    try {
      jwt = decoder.decode(token.get());
    } catch (JwtException ex) {
      return Optional.empty();
    }
    if (!"access".equals(jwt.getClaimAsString("typ"))) return Optional.empty();
    UUID sid, user;
    try {
      sid = UUID.fromString(jwt.getClaimAsString("sid"));
      user = UUID.fromString(jwt.getSubject());
    } catch (RuntimeException ex) {
      return Optional.empty();
    }
    return db
        .rows(
            """
            select coalesce(u.username,u.email) name,(u.must_change_password or u.auth_migration_required) must_change_password,
              r.code role,
              (select string_agg(p.code, ',') from role_permissions rp join permissions p on p.id=rp.permission_id
                 where rp.role_id=r.id and p.status='ACTIVE') permissions
            from auth_sessions s
            join users u on u.id=s.user_id
            left join user_roles ur on ur.user_id=u.id
            left join roles r on r.id=ur.role_id and r.status='ACTIVE'
            where s.id=:sid and s.user_id=:u and s.revoked_at is null and s.expires_at>now()
              and u.status='ACTIVE'
              -- Administrator sessions exist only after the Telegram code and end after 8 hours.
              and (r.code is distinct from 'ADMIN'
                or (s.admin_verified_at is not null and s.created_at>now()-make_interval(hours=>:adminHours)))
            """,
            "sid",
            sid,
            "u",
            user,
            "adminHours",
            adminMaxHours)
        .stream()
        .findFirst()
        .map(
            r ->
                new FinoraPrincipal(
                    user,
                    (String) r.get("name"),
                    Boolean.TRUE.equals(r.get("must_change_password")),
                    sid,
                    (String) r.get("role"),
                    r.get("permissions") == null
                        ? java.util.Set.of()
                        : java.util.Set.of(((String) r.get("permissions")).split(","))));
  }

  // ------------------------------------------------------------------ refresh

  public enum Failure {
    MISSING,
    EXPIRED,
    SIGNED_IN_ELSEWHERE,
    REUSED
  }

  public static class RefreshFailed extends RuntimeException {
    public final Failure reason;

    RefreshFailed(Failure reason) {
      super(reason.name(), null, false, false);
      this.reason = reason;
    }
  }

  /** Rotates the refresh token and issues a new access token for the same device session. */
  @Transactional(noRollbackFor = RefreshFailed.class)
  public Session refresh(HttpServletRequest req, HttpServletResponse res) {
    var token = cookie(req, REFRESH);
    if (token.isEmpty()) throw fail(res, Failure.MISSING);
    Jwt jwt;
    try {
      jwt = decoder.decode(token.get());
    } catch (JwtException ex) {
      throw fail(res, Failure.EXPIRED);
    }
    if (!"refresh".equals(jwt.getClaimAsString("typ"))) throw fail(res, Failure.EXPIRED);
    UUID sid = UUID.fromString(jwt.getClaimAsString("sid"));
    var rows =
        db.rows(
            """
            select user_id,refresh_hash,previous_hash,remember,expires_at,revoked_at,revoke_reason,
              rotated_at is not null and rotated_at>now()-make_interval(secs=>:race) recent,
              admin_verified_at is not null and (last_used_at<now()-make_interval(mins=>:idle)
                or created_at<now()-make_interval(hours=>:max)) admin_expired
            from auth_sessions where id=:sid for update
            """,
            "sid",
            sid,
            "race",
            RACE_SECONDS,
            "idle",
            adminIdleMinutes,
            "max",
            adminMaxHours);
    if (rows.isEmpty()) throw fail(res, Failure.EXPIRED);
    var row = rows.getFirst();
    UUID user = (UUID) row.get("user_id");
    if (row.get("revoked_at") != null)
      throw fail(
          res,
          "SIGNED_IN_ELSEWHERE".equals(row.get("revoke_reason"))
              ? Failure.SIGNED_IN_ELSEWHERE
              : Failure.EXPIRED);
    var expires = ((Timestamp) row.get("expires_at")).toInstant();
    if (!expires.isAfter(Instant.now())) throw fail(res, Failure.EXPIRED);
    if (Boolean.TRUE.equals(row.get("admin_expired"))) {
      // Administrator sessions: 15-minute idle timeout and 8-hour absolute lifetime.
      revoke(sid, "ADMIN_SESSION_EXPIRED");
      throw fail(res, Failure.EXPIRED);
    }
    String hash = sha256(token.get());
    if (equal(hash, (String) row.get("refresh_hash"))) {
      String next = jwt(user, sid, "refresh", Duration.between(Instant.now(), expires));
      db.run(
          """
          update auth_sessions set previous_hash=refresh_hash,refresh_hash=:h,rotated_at=now(),
            last_used_at=now() where id=:sid
          """,
          "h",
          sha256(next),
          "sid",
          sid);
      writeRefresh(
          res,
          next,
          Boolean.TRUE.equals(row.get("remember"))
              ? Duration.between(Instant.now(), expires)
              : null);
    } else if (!(Boolean.TRUE.equals(row.get("recent"))
        && equal(hash, (String) row.get("previous_hash")))) {
      // An old refresh token came back after rotation: someone holds a copy.
      log.warn("Refresh token reuse detected; revoking every session of the account");
      revokeAll(user, null, "TOKEN_REUSE");
      db.audit(user, "REFRESH_TOKEN_REUSE", sid);
      throw fail(res, Failure.REUSED);
    }
    // Within the race window a parallel tab already rotated the refresh token; only a new access
    // token is needed.
    writeAccess(res, jwt(user, sid, "access", accessTtl));
    return new Session(user, sid);
  }

  // ------------------------------------------------------------------ revocation

  public void revoke(UUID sid, String reason) {
    db.run(
        "update auth_sessions set revoked_at=now(),revoke_reason=:r where id=:id and revoked_at is"
            + " null",
        "r",
        reason,
        "id",
        sid);
  }

  /** Revokes all sessions of the user, optionally keeping one. */
  public int revokeAll(UUID user, UUID keep, String reason) {
    return db.run(
        "update auth_sessions set revoked_at=now(),revoke_reason=:r where user_id=:u and"
            + " revoked_at is null and (cast(:keep as uuid) is null or id<>cast(:keep as uuid))",
        "u",
        user,
        "keep",
        keep,
        "r",
        reason);
  }

  /** Logout: revokes the session named by either cookie and clears both cookies. */
  public void signOut(HttpServletRequest req, HttpServletResponse res) {
    for (String name : List.of(ACCESS, REFRESH))
      cookie(req, name)
          .flatMap(
              t -> {
                try {
                  return Optional.of(UUID.fromString(decoder.decode(t).getClaimAsString("sid")));
                } catch (RuntimeException ex) {
                  return Optional.empty();
                }
              })
          .ifPresent(sid -> revoke(sid, "SIGNED_OUT"));
    clear(res);
  }

  public void clear(HttpServletResponse res) {
    res.addHeader(HttpHeaders.SET_COOKIE, base(ACCESS, "", "/", "Lax").maxAge(0).build().toString());
    res.addHeader(
        HttpHeaders.SET_COOKIE,
        base(REFRESH, "", REFRESH_PATH, "Strict").maxAge(0).build().toString());
  }

  // ------------------------------------------------------------------ helpers

  private String jwt(UUID user, UUID sid, String type, Duration ttl) {
    Instant now = Instant.now();
    var claims =
        JwtClaimsSet.builder()
            .issuer(ISSUER)
            .audience(List.of(AUDIENCE))
            .subject(user.toString())
            .id(UUID.randomUUID().toString())
            .issuedAt(now)
            .expiresAt(now.plus(ttl))
            .claim("sid", sid.toString())
            .claim("typ", type)
            .build();
    return encoder
        .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
        .getTokenValue();
  }

  private void writeAccess(HttpServletResponse res, String jwt) {
    res.addHeader(
        HttpHeaders.SET_COOKIE,
        base(ACCESS, jwt, "/", "Lax").maxAge(accessTtl).build().toString());
  }

  /** {@code maxAge == null} makes a browser-session cookie (dropped when the browser closes). */
  private void writeRefresh(HttpServletResponse res, String jwt, Duration maxAge) {
    var b = base(REFRESH, jwt, REFRESH_PATH, "Strict");
    if (maxAge != null) b.maxAge(maxAge);
    res.addHeader(HttpHeaders.SET_COOKIE, b.build().toString());
  }

  private ResponseCookie.ResponseCookieBuilder base(
      String name, String value, String path, String sameSite) {
    return ResponseCookie.from(name, value)
        .httpOnly(true)
        .secure(secure)
        .sameSite(sameSite)
        .path(path);
  }

  private RefreshFailed fail(HttpServletResponse res, Failure reason) {
    clear(res);
    return new RefreshFailed(reason);
  }

  static Optional<String> cookie(HttpServletRequest req, String name) {
    if (req.getCookies() == null) return Optional.empty();
    return Arrays.stream(req.getCookies())
        .filter(c -> name.equals(c.getName()) && !c.getValue().isBlank())
        .map(Cookie::getValue)
        .findFirst();
  }

  static String sha256(String v) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static boolean equal(String a, String b) {
    return a != null
        && b != null
        && MessageDigest.isEqual(
            a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  private static String truncate(String s, int max) {
    return s == null ? null : s.length() > max ? s.substring(0, max) : s;
  }
}
