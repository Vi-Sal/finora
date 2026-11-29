package com.finora.common;

import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class Db {
  public final JdbcClient jdbc;
  private final com.finora.user.Profiles profiles;
  private final org.springframework.context.ApplicationEventPublisher events;

  /** Audit actions about sign-in and sessions: they do not change what the finance pages show. */
  private static final Set<String> NOT_FINANCIAL =
      Set.of(
          "ACCOUNT_REGISTERED",
          "SIGNED_IN",
          "PASSWORD_CHANGED",
          "SIGNED_OUT_EVERYWHERE",
          "OTHER_DEVICES_SIGNED_OUT",
          "REFRESH_TOKEN_REUSE",
          "TELEGRAM_PROFILE_UPDATED");

  public Db(
      JdbcClient jdbc,
      com.finora.user.Profiles profiles,
      org.springframework.context.ApplicationEventPublisher events) {
    this.jdbc = jdbc;
    this.profiles = profiles;
    this.events = events;
  }

  /** Tells open web pages of the user (after commit) that their data changed. */
  public void changed(UUID u, String action, UUID id) {
    if (u != null && !NOT_FINANCIAL.contains(action))
      events.publishEvent(new FinanceChanged(u, action, Origin.current(), id));
  }

  public Map<String, Object> args(Object... kv) {
    Map<String, Object> result = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) result.put((String) kv[i], kv[i + 1]);
    return result;
  }

  /** The signed-in user, always derived from the server session, never from the request. */
  public UUID user() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof com.finora.security.FinoraPrincipal fp)
      return perRequest("finora.user:" + fp.id(), () -> activeUser(auth));
    return activeUser(auth);
  }

  private UUID activeUser(org.springframework.security.core.Authentication auth) {
    var principal = auth == null ? null : auth.getPrincipal();
    // A web request's principal comes from Tokens.authenticate, which has just checked in the same
    // request that the session is live and the account ACTIVE: no second lookup needed.
    if (principal instanceof com.finora.security.FinoraPrincipal fp && fp.sessionId() != null
        && org.springframework.web.context.request.RequestContextHolder.getRequestAttributes() != null)
      return fp.id();
    java.util.Optional<com.finora.user.Profile> profile =
        principal instanceof com.finora.security.FinoraPrincipal p
            ? profiles.findById(p.id())
            : java.util.Optional.empty();
    return profile
        .filter(p -> p.status.equals("ACTIVE"))
        .map(p -> p.id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
  }

  public void lock(UUID u) {
    guardFinancialWrite();
    jdbc.sql("select id from users where id=? for update").param(u).query(UUID.class).single();
  }

  /**
   * Every financial write takes the user lock first, so this is the service-level boundary behind
   * the URL rules: an administrator (or any non-USER role) can never write financial data, whatever
   * path reaches the service. Unauthenticated contexts (scheduler, sign-up) are not affected.
   */
  public static void guardFinancialWrite() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof com.finora.security.FinoraPrincipal p
        && !com.finora.security.FinoraPrincipal.USER.equals(p.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrators can't change financial records.");
  }

  public Map<String, Object> row(String sql, Object... kv) {
    return jdbc.sql(sql).params(args(kv)).query().listOfRows().stream()
        .findFirst()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Record not found"));
  }

  public List<Map<String, Object>> rows(String sql, Object... kv) {
    return jdbc.sql(sql).params(args(kv)).query().listOfRows();
  }

  public int run(String sql, Object... kv) {
    return jdbc.sql(sql).params(args(kv)).update();
  }

  public UUID insert(String sql, Object... kv) {
    return jdbc.sql(sql).params(args(kv)).query(UUID.class).single();
  }

  /** Audit entry with a JSON snapshot (for example the version of a record before it changed). */
  public void audit(UUID u, String action, UUID id, String detailsJson) {
    run(
        "insert into audit_logs(user_id,action,resource_id,details) values(:u,:a,:id,cast(:d as"
            + " jsonb))",
        "u",
        u,
        "a",
        action,
        "id",
        id,
        "d",
        detailsJson);
    changed(u, action, id);
  }

  public void audit(UUID u, String action, UUID id) {
    run(
        "insert into audit_logs(user_id,action,resource_id) values(:u,:a,:id)",
        "u",
        u,
        "a",
        action,
        "id",
        id);
    changed(u, action, id);
  }

  public BigDecimal rate(UUID u, LocalDate day) {
    return perRequest("finora.rate:" + u + ":" + day, () -> rateQuery(u, day));
  }

  private BigDecimal rateQuery(UUID u, LocalDate day) {
    return jdbc.sql(
            "select khr_per_usd from exchange_rates where user_id=? and effective_date<=? order by"
                + " effective_date desc limit 1")
        .params(u, day)
        .query(BigDecimal.class)
        .optional()
        .orElse(null);
  }

  public LocalDate today(UUID u) {
    return perRequest("finora.today:" + u, () -> todayQuery(u));
  }

  private static final Object NONE = new Object();

  /**
   * Remembers a lookup for the rest of the current HTTP request (the dashboard otherwise repeats
   * the same timezone, exchange-rate and account lookups dozens of times per request). Outside a
   * request (scheduler, Telegram worker threads) it simply runs the lookup.
   */
  @SuppressWarnings("unchecked")
  private <T> T perRequest(String key, java.util.function.Supplier<T> lookup) {
    var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
    int scope = org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST;
    if (attrs == null || attrs.getAttribute(RequestMemo.ENABLED, scope) == null) return lookup.get();
    Object hit = attrs.getAttribute(key, scope);
    if (hit != null) return hit == NONE ? null : (T) hit;
    T value = lookup.get();
    attrs.setAttribute(key, value == null ? NONE : value, scope);
    return value;
  }

  private LocalDate todayQuery(UUID u) {
    String zone =
        jdbc.sql("select timezone from user_preferences where user_id=?")
            .param(u)
            .query(String.class)
            .single();
    return LocalDate.now(ZoneId.of(zone));
  }

  public static void require(boolean ok, String message) {
    if (!ok) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
  }

  public static void changed(int n) {
    if (n == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Record not found");
  }

  public static BigDecimal money(BigDecimal n, boolean positive) {
    require(
        n != null
            && n.stripTrailingZeros().scale() <= 4
            && n.abs().compareTo(new BigDecimal("1000000000000000")) < 0
            && (!positive || n.signum() > 0),
        "Enter a valid amount with at most four decimal places");
    return n;
  }
}
