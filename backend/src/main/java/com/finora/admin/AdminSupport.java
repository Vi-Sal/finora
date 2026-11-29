package com.finora.admin;

import com.finora.common.Db;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Shared administration helpers: reporting time zone, ranges, paging limits, masking, targets. */
@Component
public class AdminSupport {
  public final ZoneId zone;
  public final int defaultPage, maxPage, maxRanking;
  private final Db db;

  public AdminSupport(
      Db db,
      @Value("${FINORA_ADMIN_REPORTING_TIMEZONE:Asia/Phnom_Penh}") String zone,
      @Value("${FINORA_ADMIN_DEFAULT_PAGE_SIZE:20}") int defaultPage,
      @Value("${FINORA_ADMIN_MAX_PAGE_SIZE:100}") int maxPage,
      @Value("${FINORA_ADMIN_MAX_RANKING_SIZE:50}") int maxRanking) {
    this.db = db;
    this.zone = ZoneId.of(zone);
    this.defaultPage = defaultPage;
    this.maxPage = maxPage;
    this.maxRanking = maxRanking;
  }

  public String tz() {
    return zone.getId();
  }

  public LocalDate today() {
    return LocalDate.now(zone);
  }

  /** Date range from ?from&to (inclusive), defaulting to the current month in the reporting zone. */
  public LocalDate[] range(Map<String, String> q) {
    LocalDate today = today();
    LocalDate from = parse(q.get("from"), today.withDayOfMonth(1));
    LocalDate to = parse(q.get("to"), today);
    if (from.isAfter(to)) throw bad("The start date must be before the end date.");
    if (java.time.temporal.ChronoUnit.DAYS.between(from, to) > 3660) throw bad("Choose a period of up to ten years.");
    return new LocalDate[] {from, to};
  }

  private static LocalDate parse(String v, LocalDate fallback) {
    if (v == null || v.isBlank()) return fallback;
    try {
      return LocalDate.parse(v);
    } catch (RuntimeException e) {
      throw bad("Dates use the YYYY-MM-DD format.");
    }
  }

  public static String currency(Map<String, String> q) {
    String c = q.getOrDefault("currency", "USD").toUpperCase(Locale.ROOT);
    if (!Set.of("USD", "KHR").contains(c)) throw bad("Select USD or KHR.");
    return c;
  }

  /** Account statuses included in analytics (deleted accounts only when asked). */
  public static List<String> statuses(Map<String, String> q) {
    String s = q.getOrDefault("status", "ACTIVE,SUSPENDED");
    var out = new ArrayList<String>();
    for (String v : s.split(",")) {
      String t = v.strip().toUpperCase(Locale.ROOT);
      if (Set.of("ACTIVE", "SUSPENDED", "DELETED").contains(t)) out.add(t);
    }
    return out.isEmpty() ? List.of("ACTIVE", "SUSPENDED") : out;
  }

  public int pageSize(String v) {
    int n;
    try {
      n = v == null ? defaultPage : Integer.parseInt(v);
    } catch (NumberFormatException e) {
      n = defaultPage;
    }
    return Math.max(1, Math.min(maxPage, n));
  }

  public static int page(String v) {
    try {
      return Math.max(0, v == null ? 0 : Integer.parseInt(v));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  public static Map<String, Object> page(List<Map<String, Object>> content, int page, int size, long total) {
    var out = new LinkedHashMap<String, Object>();
    out.put("content", content);
    out.put("page", page);
    out.put("size", size);
    out.put("total_elements", total);
    out.put("total_pages", size == 0 ? 0 : (total + size - 1) / size);
    return out;
  }

  /** "+855••••678" style masking. */
  public static String maskPhone(Object phone) {
    if (phone == null) return null;
    String p = phone.toString();
    if (p.length() <= 7) return "•••";
    return p.substring(0, 4) + "•".repeat(Math.max(0, p.length() - 7)) + p.substring(p.length() - 3);
  }

  /** Telegram numeric ids are shown masked by default. */
  public static String maskId(Object id) {
    if (id == null) return null;
    String s = id.toString();
    return s.length() <= 4 ? "••••" : "•".repeat(s.length() - 4) + s.substring(s.length() - 4);
  }

  public static String iso(Object t) {
    if (t instanceof Timestamp ts) return ts.toInstant().toString();
    return t == null ? null : t.toString();
  }

  /** A manageable target: an existing USER account (never the administrator). */
  public Map<String, Object> target(UUID id) {
    var rows = db.rows(
        """
        select u.id,u.username,u.full_name,u.status,u.version,u.deleted_at,ur.role_id
        from users u join user_roles ur on ur.user_id=u.id where u.id=:id
        """,
        "id", id);
    if (rows.isEmpty() || ((Number) rows.getFirst().get("role_id")).intValue() != 1)
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found.");
    return rows.getFirst();
  }

  public static String reason(String r) {
    if (r == null || r.strip().length() < 3) throw bad("Give a reason (at least 3 characters).");
    String s = r.strip();
    return s.length() > 300 ? s.substring(0, 300) : s;
  }

  public static ResponseStatusException bad(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }
}
