package com.finora.calendar;

import com.finora.common.Db;
import com.finora.dashboard.Reports;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/calendar")
public class CalendarApi {
  private final Db db;
  private final Reports reports;

  public CalendarApi(Db db, Reports reports) {
    this.db = db;
    this.reports = reports;
  }

  @GetMapping("/daily-summary")
  public List<Map<String, Object>> daily(@RequestParam Map<String, String> q) {
    return reports.cash(reports.period(db.user(), q), true);
  }

  @GetMapping
  public List<Map<String, Object>> events(@RequestParam Map<String, String> q) {
    var p = reports.period(db.user(), q);
    return db.rows(
        """
        select * from (
        select id,transaction_date date,title,type,amount,currency,'/transactions' path from transactions where user_id=:u and status='POSTED'
        union all select o.id,scheduled_date,o.title,'EXPECTED_'||o.type,o.amount,w.currency,'/recurring' from recurring_occurrences o join wallets w on w.id=o.wallet_id join recurring_transactions r on r.id=o.rule_id where o.user_id=:u and not r.paused and o.status='PENDING'
        union all select id,target_date,name,'GOAL',target_amount,currency,'/savings' from saving_goals where user_id=:u and status='ACTIVE'
        union all select id,start_date,name,'BUDGET_START',amount,currency,'/budgets' from budgets where user_id=:u and not archived
        union all select id,end_date,name,'BUDGET_END',amount,currency,'/budgets' from budgets where user_id=:u and not archived
        ) e where date between :f and :t order by date,title
        """,
        "u",
        p.user(),
        "f",
        p.from(),
        "t",
        p.to());
  }
}
