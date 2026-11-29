package com.finora.security;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Password policy and hashing. New hashes are Argon2id (19 MiB, 2 iterations, 1 lane: the OWASP
 * baseline, sized for Render's 512 MB instances); legacy BCrypt hashes still verify until the user
 * migrates. Concurrent hashing is bounded so a burst of sign-ins cannot exhaust memory.
 *
 * <p>Policy (NIST SP 800-63B style): 8–128 characters (AUTH_PASSWORD_MIN_LENGTH), any Unicode including spaces, no
 * composition rules, no truncation; rejects common passwords and, when enabled, passwords found in
 * breaches via the Have I Been Pwned k-anonymity range API (only the first 5 hex characters of the
 * SHA-1 leave the server; the check fails open when the service is unreachable).
 */
@Component
public class Passwords {
  private static final Logger log = LoggerFactory.getLogger(Passwords.class);
  private static final Argon2PasswordEncoder ARGON = new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);
  private static final BCryptPasswordEncoder BCRYPT = new BCryptPasswordEncoder();
  /** A precomputed hash so unknown usernames cost the same as known ones. */
  private static final String DUMMY = ARGON.encode("finora-dummy-password-for-timing");
  private static final Set<String> COMMON =
      Set.of(
          "passwordpassword", "password1234567", "123456789012345", "qwertyuiopasdfg",
          "iloveyouiloveyou", "123456789123456", "abcdefghijklmno", "111111111111111",
          "000000000000000", "passw0rdpassw0rd", "letmeinletmein1", "welcome12345678",
          "password", "password1", "password12", "password123", "passw0rd", "p@ssw0rd", "12345678",
          "123456789", "1234567890", "87654321", "11111111", "00000000", "qwertyui", "qwerty123",
          "qwertyuiop", "iloveyou", "iloveyou1", "sunshine", "princess", "football", "baseball",
          "welcome1", "welcome123", "abc12345", "abcd1234", "admin123", "letmein1", "trustno1",
          "zaq12wsx", "1q2w3e4r", "asdfghjk", "superman", "starwars", "finora123", "monkey123",
          "finorafinorafinora", "qwerty123456789", "123412341234123", "aaaaaaaaaaaaaaa",
          "password123456789", "administrator123", "trustno1trustno1", "changemechangeme");

  private final AuthPolicy policy;
  private final Semaphore slots;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
  private final String rangeUrl;

  public Passwords(
      AuthPolicy policy,
      @Value("${AUTH_HASH_CONCURRENCY:4}") int concurrency,
      @Value("${AUTH_BREACH_RANGE_URL:https://api.pwnedpasswords.com/range/}") String rangeUrl) {
    this.policy = policy;
    this.slots = new Semaphore(Math.max(1, concurrency), true);
    this.rangeUrl = rangeUrl;
  }

  public String hash(String raw) {
    return bounded(() -> ARGON.encode(raw));
  }

  /** Verifies Argon2id or legacy BCrypt; a null hash still spends the same time. */
  public boolean matches(String raw, String hash) {
    if (raw == null) return false;
    return bounded(
        () -> {
          if (hash == null) {
            ARGON.matches(raw, DUMMY);
            return false;
          }
          if (hash.startsWith("$argon2")) return ARGON.matches(raw, hash);
          if (hash.startsWith("$2")) return BCRYPT.matches(raw, hash);
          return false;
        });
  }

  public boolean legacy(String hash) {
    return hash != null && !hash.startsWith("$argon2");
  }

  private <T> T bounded(java.util.function.Supplier<T> work) {
    try {
      if (!slots.tryAcquire(10, TimeUnit.SECONDS))
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Sign-in is busy. Try again in a moment.");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    try {
      return work.get();
    } finally {
      slots.release();
    }
  }

  /**
   * Throws 400 with a user-facing reason when the password is unacceptable. The confirm value must
   * match exactly. Username and full name may not be the password.
   */
  public void validate(String password, String confirm, String username, String fullName) {
    if (password == null) problem("Enter a password.");
    int length = password.codePointCount(0, password.length());
    if (length < policy.passwordMin) problem("Use at least " + policy.passwordMin + " characters.");
    if (length > policy.passwordMax) problem("Use at most " + policy.passwordMax + " characters.");
    if (password.chars().anyMatch(ch -> Character.isISOControl(ch) && ch != '\t'))
      problem("Remove control characters from the password.");
    if (confirm != null && !password.equals(confirm)) problem("The passwords don't match.");
    String folded = Normalizer.normalize(password, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    if (COMMON.contains(folded) || folded.chars().distinct().count() < 4)
      problem("That password is too common. Choose something less predictable.");
    if (username != null && !username.isBlank() && folded.contains(username.toLowerCase(Locale.ROOT)))
      problem("Don't include your username in the password.");
    if (fullName != null && folded.equals(fullName.strip().toLowerCase(Locale.ROOT)))
      problem("Don't use your name as the password.");
    if (policy.breachedPasswordCheck && breached(password))
      problem("This password has appeared in a data breach. Choose a different one.");
  }

  boolean breached(String password) {
    try {
      byte[] sha = MessageDigest.getInstance("SHA-1").digest(password.getBytes(StandardCharsets.UTF_8));
      var hex = new StringBuilder();
      for (byte b : sha) hex.append(String.format("%02X", b));
      String prefix = hex.substring(0, 5), suffix = hex.substring(5);
      var req =
          HttpRequest.newBuilder(URI.create(rangeUrl + prefix))
              .timeout(Duration.ofSeconds(3))
              .header("Add-Padding", "true")
              .header("User-Agent", "Finora-PasswordCheck")
              .GET()
              .build();
      var res = http.send(req, HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() != 200) return false;
      for (String line : res.body().split("\r?\n")) {
        int colon = line.indexOf(':');
        if (colon > 0 && line.substring(0, colon).equalsIgnoreCase(suffix)) {
          String count = line.substring(colon + 1).trim();
          return !count.equals("0"); // padding entries have a count of 0
        }
      }
      return false;
    } catch (Exception e) {
      log.debug("Breached-password check unavailable: {}", e.getClass().getSimpleName());
      return false; // fail open: availability of sign-up must not depend on a third party
    }
  }

  private static void problem(String message) {
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }
}
