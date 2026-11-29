package com.finora.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Authentication settings (AUTH_* environment variables) and the keyed hash used for one-time
 * codes, registration tokens, browser bindings and recovery codes. Only HMAC-SHA256 digests of
 * such secrets are ever stored.
 */
@Component
public class AuthPolicy {
  private static final Logger log = LoggerFactory.getLogger(AuthPolicy.class);
  public static final SecureRandom RANDOM = new SecureRandom();

  public final int otpTtlSeconds, otpCooldownSeconds, otpMaxAttempts, otpMaxSendsPerHour;
  public final int registrationTokenTtlSeconds, registrationTtlSeconds, resetTokenTtlSeconds;
  public final int passwordMin, passwordMax, recoveryCodes;
  public final boolean phoneCollection, breachedPasswordCheck;
  private final SecretKeySpec key;

  public AuthPolicy(
      Environment env,
      @Value("${AUTH_OTP_TTL_SECONDS:300}") int otpTtlSeconds,
      @Value("${AUTH_OTP_RESEND_COOLDOWN_SECONDS:60}") int otpCooldownSeconds,
      @Value("${AUTH_OTP_MAX_ATTEMPTS:5}") int otpMaxAttempts,
      @Value("${AUTH_OTP_MAX_SENDS_PER_HOUR:5}") int otpMaxSendsPerHour,
      @Value("${AUTH_REGISTRATION_TOKEN_TTL_SECONDS:600}") int registrationTokenTtlSeconds,
      @Value("${AUTH_REGISTRATION_SESSION_TTL_SECONDS:1800}") int registrationTtlSeconds,
      @Value("${AUTH_PASSWORD_RESET_TOKEN_TTL_SECONDS:600}") int resetTokenTtlSeconds,
      @Value("${AUTH_PASSWORD_MIN_LENGTH:15}") int passwordMin,
      @Value("${AUTH_PASSWORD_MAX_LENGTH:128}") int passwordMax,
      @Value("${AUTH_RECOVERY_CODES_COUNT:10}") int recoveryCodes,
      @Value("${FINORA_TELEGRAM_PHONE_COLLECTION_ENABLED:true}") boolean phoneCollection,
      @Value("${AUTH_BREACHED_PASSWORD_CHECK:true}") boolean breachedPasswordCheck,
      @Value("${AUTH_OTP_HMAC_SECRET:}") String secret) {
    this.otpTtlSeconds = otpTtlSeconds;
    this.otpCooldownSeconds = otpCooldownSeconds;
    this.otpMaxAttempts = otpMaxAttempts;
    this.otpMaxSendsPerHour = otpMaxSendsPerHour;
    this.registrationTokenTtlSeconds = registrationTokenTtlSeconds;
    this.registrationTtlSeconds = registrationTtlSeconds;
    this.resetTokenTtlSeconds = resetTokenTtlSeconds;
    this.passwordMin = Math.max(8, passwordMin);
    this.passwordMax = Math.max(this.passwordMin, passwordMax);
    this.recoveryCodes = recoveryCodes;
    this.phoneCollection = phoneCollection;
    this.breachedPasswordCheck = breachedPasswordCheck;
    byte[] raw = secret.getBytes(StandardCharsets.UTF_8);
    if (raw.length < 32) {
      if (Arrays.asList(env.getActiveProfiles()).contains("prod"))
        throw new IllegalStateException("AUTH_OTP_HMAC_SECRET (at least 32 bytes) is required in production");
      raw = new byte[32];
      RANDOM.nextBytes(raw);
      log.warn("AUTH_OTP_HMAC_SECRET is not set; using a random key, so pending codes end on restart");
    }
    this.key = new SecretKeySpec(raw, "HmacSHA256");
  }

  /** Keyed digest (hex) of a secret value; the purpose separates otherwise equal inputs. */
  public String digest(String purpose, String value) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      byte[] out = mac.doFinal((purpose + "\u0000" + value).getBytes(StandardCharsets.UTF_8));
      var sb = new StringBuilder(64);
      for (byte b : out) sb.append(String.format("%02x", b));
      return sb.toString();
    } catch (Exception e) {
      throw new IllegalStateException("HMAC unavailable");
    }
  }

  /** Constant-time comparison of two hex digests. */
  public static boolean same(String a, String b) {
    if (a == null || b == null) return false;
    return java.security.MessageDigest.isEqual(
        a.getBytes(StandardCharsets.US_ASCII), b.getBytes(StandardCharsets.US_ASCII));
  }

  /** URL-safe random token with the given number of random bytes. */
  public static String token(int bytes) {
    byte[] b = new byte[bytes];
    RANDOM.nextBytes(b);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  /** Six (or n) decimal digits from SecureRandom, leading zeros kept. */
  public static String digits(int n) {
    var sb = new StringBuilder(n);
    for (int i = 0; i < n; i++) sb.append(RANDOM.nextInt(10));
    return sb.toString();
  }
}
