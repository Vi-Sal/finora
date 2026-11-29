package com.finora.security;

import com.finora.common.Db;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Finora login usernames and full names: normalisation, validation and availability. */
@Component
public class Usernames {
  private static final Set<String> RESERVED =
      Set.of(
          "admin", "administrator", "root", "system", "support", "help", "security", "finora",
          "finorabot", "finora_bot", "finoraperonalfinancebot", "telegram", "official", "staff",
          "moderator", "api", "null", "undefined", "owner", "billing", "account", "accounts");

  private final Db db;

  public Usernames(Db db) {
    this.db = db;
  }

  /** Trims, drops one leading @ and lower-cases with a locale-independent rule. */
  public static String normalize(String raw) {
    if (raw == null) return "";
    String s = raw.strip();
    if (s.startsWith("@")) s = s.substring(1);
    return s.toLowerCase(Locale.ROOT);
  }

  /** The username as typed (without @), or null when the format is invalid. */
  public static String problem(String raw) {
    String n = normalize(raw);
    if (n.isEmpty()) return "Enter a username.";
    if (n.length() < 5 || n.length() > 32) return "Use 5 to 32 characters.";
    if (!n.matches("[a-z0-9_]+")) return "Use only letters, numbers and underscores.";
    if (RESERVED.contains(n)) return "That username is reserved.";
    return null;
  }

  public static String display(String raw) {
    String s = raw == null ? "" : raw.strip();
    return s.startsWith("@") ? s.substring(1) : s;
  }

  /** True when no account and no open registration (other than {@code except}) uses the name. */
  public boolean available(String normalized, UUID exceptUser, UUID exceptRegistration) {
    boolean user =
        !db.rows(
                "select 1 from users where (normalized_username=:n or lower(username)=:n) and (cast(:u as uuid) is null or id<>:u)",
                "n", normalized, "u", exceptUser)
            .isEmpty();
    if (user) return false;
    return db.rows(
            """
            select 1 from auth_registrations where normalized_username=:n
              and status not in ('COMPLETED','EXPIRED','CANCELLED') and expires_at>now()
              and (cast(:r as uuid) is null or id<>:r)
            """,
            "n", normalized, "r", exceptRegistration)
        .isEmpty();
  }

  /** Validated, whitespace-collapsed full name (Khmer, Latin and other scripts). */
  public static String fullName(String raw) {
    String s = raw == null ? "" : Normalizer.normalize(raw, Normalizer.Form.NFC).strip().replaceAll("\\s+", " ");
    int length = s.codePointCount(0, s.length());
    if (length < 2 || length > 100) bad("Enter your full name (2 to 100 characters).");
    boolean ok =
        s.codePoints()
            .allMatch(
                c -> {
                  int type = Character.getType(c);
                  return Character.isLetter(c)
                      || type == Character.NON_SPACING_MARK
                      || type == Character.COMBINING_SPACING_MARK
                      || type == Character.ENCLOSING_MARK
                      || c == ' ' || c == '\'' || c == '’' || c == '-' || c == '.';
                });
    if (!ok) bad("Use letters, spaces, apostrophes and hyphens only.");
    if (s.codePoints().noneMatch(Character::isLetter)) bad("Enter your full name.");
    return s;
  }

  private static void bad(String message) {
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }
}
