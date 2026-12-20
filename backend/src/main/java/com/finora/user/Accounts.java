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
  private final com.finora.security.Menus menus;

  @org.springframework.beans.factory.annotation.Autowired
  private Appearance appearance;

  public Accounts(
      Db db, com.finora.security.PasswordAuth passwords, com.finora.security.Tokens tokens,
      com.finora.security.Menus menus) {
    this.menus = menus;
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
    var me = new java.util.LinkedHashMap<>(profile());
    // Finora 1.8: role, permissions and navigation come from the database for this account.
    var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
    String role = null;
    java.util.Set<String> permissions = java.util.Set.of();
    if (auth != null && auth.getPrincipal() instanceof com.finora.security.FinoraPrincipal p) {
      role = p.role();
      permissions = p.permissions() == null ? java.util.Set.of() : new java.util.TreeSet<>(p.permissions());
    }
    me.put("role", role);
    me.put("permissions", permissions);
    me.put("menus", menus.forRole(role));
    me.put("default_route", com.finora.security.Menus.defaultRoute(role));
    me.put("telegram_connected", me.get("telegram_verified_at") != null || me.get("telegram_linked_at") != null);
    // Finora 2.0: the account's appearance, so the shell can apply it without another request.
    me.put("appearance", appearance.read(db.user()));
    return me;
  }

  private Map<String, Object> profile() {
    return db.row(
        """
        select u.id,u.full_name,u.picture,u.status,u.use_telegram_photo,(select (extract(epoch from av.updated_at)*1000)::bigint from user_avatars av where av.user_id=u.id and u.use_telegram_photo) avatar_version,
          u.created_at,u.last_login,u.username,
          (u.must_change_password or u.auth_migration_required) must_change_password,
          u.auth_migration_required migration_required,'password' auth_method,
          u.phone_number is not null has_phone,
          case when u.phone_number is null then null
            else left(u.phone_number,4)||repeat('•',greatest(length(u.phone_number)-7,0))||right(u.phone_number,3) end phone_masked,
          u.phone_number_source phone_source,u.phone_number_shared_at phone_shared_at,
          a.telegram_username,a.linked_at telegram_linked_at,a.verified_at telegram_verified_at
        from users u left join telegram_accounts a on a.user_id=u.id and a.status<>'DISCONNECTED'
        where u.id=:u
        """,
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

  public record LanguageRequest(String language) {}

  // A display preference shared by both roles. No access to financial settings.
  @PatchMapping("/account/language")
  public Map<String, String> language(@RequestBody LanguageRequest request) {
    String language = request.language();
    require("en".equals(language) || "km".equals(language), "Language must be en or km.");
    db.run("update user_preferences set language=:language where user_id=:u",
        "language", language, "u", db.user());
    return Map.of("language", language);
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
    boolean hasPassword =
        !db.rows("select id from users where id=:u and password_hash is not null", "u", u)
            .isEmpty();
    require(hasPassword && passwords.verify(u, confirm.password()), "Enter your current password to confirm");
    changed(db.run("delete from users where id=:u", "u", u));
    tokens.clear(response);
  }
}
