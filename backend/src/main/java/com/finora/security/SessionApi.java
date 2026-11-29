package com.finora.security;

import com.finora.common.Db;
import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

/** Token refresh and device sessions. */
@RestController
@RequestMapping("/api/v1/auth")
public class SessionApi {
  private final Db db;
  private final Tokens tokens;

  public SessionApi(Db db, Tokens tokens) {
    this.db = db;
    this.tokens = tokens;
  }

  /**
   * Exchanges the refresh cookie for a new access token and a rotated refresh token. Answers 401
   * with a {@code code} the client can show: MISSING, EXPIRED, SIGNED_IN_ELSEWHERE or REUSED.
   */
  @PostMapping("/refresh")
  public ResponseEntity<Map<String, Object>> refresh(
      HttpServletRequest req, HttpServletResponse res) {
    try {
      var s = tokens.refresh(req, res);
      boolean locked =
          db.rows(
                  "select id from users where id=:u and (status<>'ACTIVE' or"
                      + " locked_until>now())",
                  "u",
                  s.user())
              .size()
              > 0;
      if (locked) {
        tokens.revoke(s.sessionId(), "ACCOUNT_LOCKED");
        tokens.clear(res);
        return failure("EXPIRED");
      }
      return ResponseEntity.ok(Map.of("refreshed", true));
    } catch (Tokens.RefreshFailed ex) {
      return failure(ex.reason.name());
    }
  }

  private static ResponseEntity<Map<String, Object>> failure(String code) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(
            Map.of(
                "status",
                401,
                "code",
                code,
                "detail",
                code.equals("SIGNED_IN_ELSEWHERE")
                    ? "You signed in on another device, so this one was signed out."
                    : code.equals("REUSED")
                        ? "For your security, every device was signed out. Sign in again."
                        : "Please sign in again."));
  }

  /** Signs out every device of the user, including this one. */
  @PostMapping("/sessions/revoke-all")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void revokeAll(HttpServletResponse res) {
    UUID u = db.user();
    tokens.revokeAll(u, null, "SIGNED_OUT_EVERYWHERE");
    tokens.clear(res);
    db.audit(u, "SIGNED_OUT_EVERYWHERE", u);
  }

  /** Recent device sessions (at most one is active at a time). */
  @GetMapping("/sessions")
  public List<Map<String, Object>> sessions() {
    var current =
        SecurityContextHolder.getContext().getAuthentication().getPrincipal()
                instanceof FinoraPrincipal p
            ? p.sessionId()
            : null;
    return db
        .rows(
            """
            select id,user_agent,created_at,last_used_at,expires_at,revoked_at,revoke_reason
            from auth_sessions where user_id=:u order by created_at desc limit 10
            """,
            "u",
            db.user())
        .stream()
        .map(
            r -> {
              var m = new LinkedHashMap<>(r);
              m.put("current", r.get("id").equals(current));
              return (Map<String, Object>) m;
            })
        .toList();
  }
}
