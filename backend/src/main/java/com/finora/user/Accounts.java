package com.finora.user;

import static com.finora.common.Db.*;

import com.finora.common.Db;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Transactional
public class Accounts {
  private final Db db;
  private final com.finora.security.PasswordAuth passwords;
  private final com.finora.security.Tokens tokens;

  public Accounts(
      Db db, com.finora.security.PasswordAuth passwords, com.finora.security.Tokens tokens) {
    this.db = db;
    this.passwords = passwords;
    this.tokens = tokens;
  }

  @GetMapping("/auth/csrf")
  public Map<String, String> csrf(CsrfToken token) {
    return Map.of("header", token.getHeaderName(), "token", token.getToken());
  }

  @GetMapping({"/auth/me", "/users/me"})
  public Map<String, Object> me() {
    return db.row(
        "select id,email,full_name,picture,status,created_at,last_login,username,must_change_password,"
            + "case when username is null then 'google' else 'password' end auth_method from users"
            + " where id=:u",
        "u",
        db.user());
  }

  @PatchMapping("/users/me")
  public Map<String, Object> rename(@RequestBody Map<String, String> body) {
    String name = body.get("full_name");
    require(name != null && !name.isBlank() && name.length() <= 160, "Enter a name");
    db.run(
        "update users set full_name=:n,updated_at=now() where id=:u",
        "n",
        name.strip(),
        "u",
        db.user());
    return me();
  }

  @GetMapping("/preferences")
  public Map<String, Object> prefs() {
    return db.row("select * from user_preferences where user_id=:u", "u", db.user());
  }

  @PatchMapping("/preferences")
  public Map<String, Object> prefs(@RequestBody Map<String, Object> patch) {
    UUID u = db.user();
    db.lock(u);
    for (var k : patch.keySet()) {
      Object v = patch.get(k);
      require(v != null || k.equals("default_wallet"), "Missing preference");
      Object parsed =
          switch (k) {
            case "theme", "currency" -> v.toString();
            case "dashboard_layout" -> {
              require(Set.of("comfortable", "compact").contains(v), "Invalid layout");
              yield v;
            }
            case "timezone" -> ZoneId.of(v.toString()).getId();
            case "week_start", "cycle_start" -> Integer.parseInt(v.toString());
            case "safety_buffer" -> money(new BigDecimal(v.toString()), false);
            case "default_wallet" -> {
              if (v == null) yield null;
              var id = UUID.fromString(v.toString());
              db.row(
                  "select id from wallets where user_id=:u and id=:id and not archived",
                  "u",
                  u,
                  "id",
                  id);
              yield id;
            }
            case "onboarded", "privacy", "reduced_motion", "notifications_enabled" -> {
              require(v instanceof Boolean, "Select true or false");
              if (k.equals("onboarded") && Boolean.TRUE.equals(v))
                require(
                    !db.rows("select id from wallets where user_id=:u and not archived", "u", u)
                        .isEmpty(),
                    "Create a wallet first");
              yield v;
            }
            default -> throw new IllegalArgumentException();
          };
      db.run("update user_preferences set " + k + "=:v where user_id=:u", "v", parsed, "u", u);
    }
    return prefs();
  }

  @GetMapping("/users/me/export")
  public ResponseEntity<Map<String, Object>> export() {
    UUID u = db.user();
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("profile", me());
    for (String t :
        List.of(
            "user_preferences",
            "wallets",
            "categories",
            "transactions",
            "transaction_entries",
            "transaction_tags",
            "tags",
            "transaction_attachments",
            "budgets",
            "saving_goals",
            "saving_contributions",
            "recurring_transactions",
            "recurring_occurrences",
            "exchange_rates",
            "notifications",
            "audit_logs"))
      result.put(t, db.rows("select * from " + t + " where user_id=:u", "u", u));
    return ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=finora-export.json")
        .body(result);
  }

  public record Confirmation(String confirmation, String password) {}

  @DeleteMapping("/users/me")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(
      @RequestBody Confirmation confirm,
      HttpServletRequest request,
      jakarta.servlet.http.HttpServletResponse response) {
    require("DELETE FINORA".equals(confirm.confirmation()), "Type DELETE FINORA to confirm");
    UUID u = db.user();
    var principal =
        org.springframework.security.core.context.SecurityContextHolder.getContext()
            .getAuthentication()
            .getPrincipal();
    boolean hasPassword =
        !db.rows("select id from users where id=:u and password_hash is not null", "u", u)
            .isEmpty();
    if (principal instanceof org.springframework.security.oauth2.core.oidc.user.OidcUser oidc)
      require(
          oidc.getIdToken().getIssuedAt().isAfter(java.time.Instant.now().minusSeconds(300)),
          "Sign in again before deleting your account");
    else if (hasPassword)
      require(passwords.verify(u, confirm.password()), "Enter your current password to confirm");
    else
      // Google-only accounts must have signed in within the last five minutes.
      require(
          principal instanceof com.finora.security.FinoraPrincipal p
              && !db.rows(
                      "select id from auth_sessions where id=:s and created_at>now()-interval '5"
                          + " minutes'",
                      "s",
                      p.sessionId())
                  .isEmpty(),
          "Sign in again before deleting your account");
    changed(db.run("delete from users where id=:u", "u", u));
    tokens.clear(response);
  }
}
