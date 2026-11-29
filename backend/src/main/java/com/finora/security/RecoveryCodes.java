package com.finora.security;

import com.finora.common.Db;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * Single-use backup recovery codes (default 10, format {@code xxxxx-xxxxx}, ~50 bits each).
 * Shown once, stored only as keyed hashes, consumed atomically, never sent to Telegram or alerts.
 */
@Service
public class RecoveryCodes {
  private static final char[] ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789".toCharArray();
  private final Db db;
  private final AuthPolicy policy;

  public RecoveryCodes(Db db, AuthPolicy policy) {
    this.db = db;
    this.policy = policy;
  }

  /** Replaces all of the user's codes and returns the new plain codes (to show once). */
  public List<String> generate(UUID user) {
    db.run("delete from auth_recovery_codes where user_id=:u", "u", user);
    var codes = new ArrayList<String>();
    for (int i = 0; i < policy.recoveryCodes; i++) {
      var sb = new StringBuilder();
      for (int j = 0; j < 10; j++) {
        if (j == 5) sb.append('-');
        sb.append(ALPHABET[AuthPolicy.RANDOM.nextInt(ALPHABET.length)]);
      }
      codes.add(sb.toString());
      db.run("insert into auth_recovery_codes(user_id,code_hash) values(:u,:h)", "u", user, "h", hash(sb.toString()));
    }
    return codes;
  }

  public int remaining(UUID user) {
    return ((Number) db.row("select count(*) n from auth_recovery_codes where user_id=:u and used_at is null", "u", user).get("n")).intValue();
  }

  /** Consumes a code of the user; true only for an unused, matching code (atomic). */
  public boolean redeem(UUID user, String code) {
    String normalized = code == null ? "" : code.strip().toLowerCase(Locale.ROOT).replaceAll("[\\s-]", "");
    if (!normalized.matches("[a-z0-9]{10}")) return false;
    String formatted = normalized.substring(0, 5) + "-" + normalized.substring(5);
    return db.run(
            "update auth_recovery_codes set used_at=now() where user_id=:u and code_hash=:h and used_at is null",
            "u", user, "h", hash(formatted))
        == 1;
  }

  private String hash(String code) {
    return policy.digest("recovery", code);
  }
}
