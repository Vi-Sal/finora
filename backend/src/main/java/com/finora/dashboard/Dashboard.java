package com.finora.dashboard;

import com.finora.common.Db;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class Dashboard {
  private final Reports r;
  private final Db db;

  public Dashboard(Reports r, Db db) {
    this.r = r;
    this.db = db;
  }

  private Reports.Period p(Map<String, String> q) {
    return r.period(db.user(), q);
  }

  @GetMapping({"/dashboard/summary", "/analytics/overview", "/analytics/savings"})
  public Map<String, Object> summary(@RequestParam Map<String, String> q) {
    return r.summary(p(q));
  }

  @GetMapping({"/dashboard/cash-flow", "/analytics/income", "/analytics/expenses"})
  public List<Map<String, Object>> cash(@RequestParam Map<String, String> q) {
    return r.cash(p(q), "day".equals(q.get("group")));
  }

  @GetMapping({"/dashboard/spending-breakdown", "/analytics/categories"})
  public List<Map<String, Object>> categories(@RequestParam Map<String, String> q) {
    return r.categories(p(q));
  }

  @GetMapping({"/dashboard/balance-trend", "/analytics/trends"})
  public List<Map<String, Object>> trend(@RequestParam Map<String, String> q) {
    return r.trend(p(q));
  }

  @GetMapping("/dashboard/insights")
  public List<Map<String, Object>> insights(@RequestParam Map<String, String> q) {
    return r.insights(p(q));
  }

  @GetMapping("/dashboard/wallet-allocation")
  public List<Map<String, Object>> allocation(@RequestParam Map<String, String> q) {
    return r.allocation(p(q));
  }
}
