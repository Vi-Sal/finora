package com.finora.common;

import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class Db {
  public final JdbcClient jdbc;
  private final com.finora.user.Profiles profiles;

  public Db(JdbcClient jdbc, com.finora.user.Profiles profiles) {
    this.jdbc = jdbc;
    this.profiles = profiles;
  }

  public Map<String, Object> args(Object... kv) {
    Map<String, Object> result = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) result.put((String) kv[i], kv[i + 1]);
    return result;
  }

  public UUID user() {
    var principal =
        (OidcUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    return profiles
        .findBySubject(principal.getSubject())
        .filter(p -> p.status.equals("ACTIVE"))
        .map(p -> p.id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
  }

  public void lock(UUID u) {
    jdbc.sql("select id from users where id=? for update").param(u).query(UUID.class).single();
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

  public void audit(UUID u, String action, UUID id) {
    run(
        "insert into audit_logs(user_id,action,resource_id) values(:u,:a,:id)",
        "u",
        u,
        "a",
        action,
        "id",
        id);
  }

  public BigDecimal rate(UUID u, LocalDate day) {
    return jdbc.sql(
            "select khr_per_usd from exchange_rates where user_id=? and effective_date<=? order by"
                + " effective_date desc limit 1")
        .params(u, day)
        .query(BigDecimal.class)
        .optional()
        .orElse(null);
  }

  public LocalDate today(UUID u) {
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
