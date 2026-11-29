package com.finora.dashboard;

import com.finora.common.Db;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class Dashboard {
  private final Reports r;
  private final Db db;
  private final ReportCache cache;

  public Dashboard(Reports r, Db db, ReportCache cache) {
    this.r = r;
    this.db = db;
    this.cache = cache;
  }

  private Map<String, Object> cachedSummary(Reports.Period p) {
    return cache.get(p.user(), "summary", p, () -> r.summary(p));
  }

  private Reports.Period p(Map<String, String> q) {
    return r.period(db.user(), q);
  }

  @GetMapping({"/dashboard/summary", "/analytics/overview", "/analytics/savings"})
  public Map<String, Object> summary(@RequestParam Map<String, String> q) {
    return cachedSummary(p(q));
  }

  @GetMapping({"/dashboard/cash-flow", "/analytics/income", "/analytics/expenses"})
  public List<Map<String, Object>> cash(@RequestParam Map<String, String> q) {
    var p = p(q);
    boolean day = "day".equals(q.get("group"));
    return cache.get(p.user(), "cash:" + day, p, () -> r.cash(p, day));
  }

  @GetMapping({"/dashboard/spending-breakdown", "/analytics/categories"})
  public List<Map<String, Object>> categories(@RequestParam Map<String, String> q) {
    var p = p(q);
    return cache.get(p.user(), "categories", p, () -> r.categories(p));
  }

  @GetMapping({"/dashboard/balance-trend", "/analytics/trends"})
  public List<Map<String, Object>> trend(@RequestParam Map<String, String> q) {
    var p = p(q);
    return cache.get(p.user(), "trend", p, () -> r.trend(p));
  }

  @GetMapping("/dashboard/insights")
  public List<Map<String, Object>> insights(@RequestParam Map<String, String> q) {
    var p = p(q);
    return cache.get(p.user(), "insights", p, () -> r.insights(p, cachedSummary(p)));
  }

  @GetMapping("/dashboard/wallet-allocation")
  public List<Map<String, Object>> allocation(@RequestParam Map<String, String> q) {
    var p = p(q);
    return cache.get(p.user(), "allocation", p, () -> r.allocation(p));
  }
}
