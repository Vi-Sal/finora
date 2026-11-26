package com.finora.analytics;

import com.finora.common.Db;
import com.finora.dashboard.Reports;
import java.math.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/analytics")
public class Patterns {
  private final Db db;
  private final Reports reports;

  public Patterns(Db db, Reports reports) {
    this.db = db;
    this.reports = reports;
  }

  @GetMapping("/patterns")
  public Map<String, Object> patterns(@RequestParam Map<String, String> query) {
    UUID u = db.user();
    var p = reports.period(u, query);
    var args =
        db.args(
            "u",
            u,
            "f",
            p.from(),
            "t",
            p.to(),
            "c",
            p.currency(),
            "rate",
            db.rate(u, db.today(u)),
            "w",
            p.wallet());
    String scope = p.wallet() == null ? "" : " and a.wallet_id=:w";
    String base =
        " from financial_activity a where a.user_id=:u and a.transaction_date between :f and :t"
            + scope;
    String total = Reports.sum("converted(a.expense,a.currency,:c,a.historical_rate)");
    var result = new LinkedHashMap<String, Object>();
    result.put(
        "weekdays",
        db.jdbc
            .sql(
                "select extract(isodow from a.transaction_date)::int weekday,"
                    + total
                    + " amount"
                    + base
                    + " and a.expense<>0 group by 1 order by 1")
            .params(args)
            .query()
            .listOfRows());
    result.put(
        "largest",
        db.jdbc
            .sql(
                "select"
                    + " a.id,a.title,a.transaction_date,a.currency,a.amount,converted(a.expense,a.currency,:c,a.historical_rate)"
                    + " base_amount"
                    + base
                    + " and a.expense>0 order by base_amount desc nulls last limit 5")
            .params(args)
            .query()
            .listOfRows());
    result.put("wallets", reports.allocation(p));
    result.put("daily", reports.cash(p, true));
    var current = reports.totals(p);
    var year =
        reports.totals(
            new Reports.Period(
                u, p.from().minusYears(1), p.to().minusYears(1), p.currency(), p.wallet()));
    result.put("prior_year", year);
    BigDecimal spend = (BigDecimal) current.get("expenses");
    result.put(
        "daily_average",
        spend == null
            ? null
            : spend.divide(
                BigDecimal.valueOf(ChronoUnit.DAYS.between(p.from(), p.to()) + 1),
                4,
                RoundingMode.HALF_EVEN));
    result.put(
        "monthly_balance",
        reports.trend(p).stream()
            .collect(
                java.util.stream.Collectors.toMap(
                    r -> r.get("date").toString().substring(0, 7),
                    r -> r,
                    (earlier, later) -> later,
                    LinkedHashMap::new))
            .values());
    return result;
  }
}
