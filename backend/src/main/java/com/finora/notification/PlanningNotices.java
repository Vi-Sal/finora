package com.finora.notification;

import com.finora.budget.Budgets;
import com.finora.common.Db;
import com.finora.dashboard.Reports;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class PlanningNotices {
  private final Db db;
  private final Notifications notices;
  private final Reports reports;

  public PlanningNotices(Db db, Notifications notices, Reports reports) {
    this.db = db;
    this.notices = notices;
    this.reports = reports;
  }

  @Scheduled(fixedDelay = 300000, initialDelay = 1500)
  public void refresh() {
    for (var user :
        db.rows("select user_id from user_preferences where notifications_enabled and onboarded"))
      refresh((UUID) user.get("user_id"));
  }

  public void refresh(UUID u) {
    LocalDate today = db.today(u);
    for (var b :
        db.rows(
            Budgets.QUERY + " and not b.archived and :d between b.start_date and b.end_date",
            "u",
            u,
            "d",
            today)) {
      var usage = (BigDecimal) b.get("usage");
      if (usage == null || usage.compareTo((BigDecimal) b.get("threshold")) < 0) continue;
      boolean exceeded = usage.compareTo(BigDecimal.valueOf(100)) >= 0;
      String kind = exceeded ? "BUDGET_EXCEEDED" : "BUDGET_WARNING";
      notices.send(
          u,
          kind,
          b.get("name").toString(),
          exceeded
              ? "Spending has reached the budget limit."
              : "Spending has reached your alert threshold.",
          "/budgets",
          kind + b.get("id") + b.get("start_date"));
    }
    for (var g :
        db.rows(
            """
            select g.* from goal_balances g where g.user_id=:u and g.status='ACTIVE' and g.planned_amount>0 and not exists
            (select 1 from saving_contributions c where c.saving_goal_id=g.id and c.signed_amount>0 and
             c.contribution_date>=date_trunc(case g.frequency when 'WEEKLY' then 'week' when 'DAILY' then 'day' else 'month' end,:day::date)::date)
            """,
            "u",
            u,
            "day",
            today)) {
      String suffix =
          switch (g.get("frequency").toString()) {
            case "DAILY" -> today.toString();
            case "WEEKLY" -> today.with(java.time.DayOfWeek.MONDAY).toString();
            default -> YearMonth.from(today).toString();
          };
      notices.send(
          u,
          "SAVING_DUE",
          g.get("name").toString(),
          "Your planned contribution is due this period.",
          "/savings",
          "plan:" + g.get("id") + suffix);
    }
    LocalDate last = today.withDayOfMonth(1).minusDays(1);
    if (!db.rows(
            "select id from transactions where user_id=:u and status='POSTED' and transaction_date"
                + " between :f and :t limit 1",
            "u",
            u,
            "f",
            last.withDayOfMonth(1),
            "t",
            last)
        .isEmpty()) {
      notices.send(
          u,
          "MONTHLY_SUMMARY",
          last.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
              + " financial summary",
          "Your previous month’s activity is ready to review.",
          "/analytics?period=Last%20month",
          "summary:" + YearMonth.from(last));
    }
  }
}
