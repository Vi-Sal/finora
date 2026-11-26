package com.finora.recurring;

import static com.finora.common.Db.*;

import com.finora.common.Db;
import com.finora.notification.Notifications;
import com.finora.transaction.Ledger;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class Recurrence {
  private final Db db;
  private final Ledger ledger;
  private final Notifications notices;

  public Recurrence(Db db, Ledger ledger, Notifications notices) {
    this.db = db;
    this.ledger = ledger;
    this.notices = notices;
  }

  public static LocalDate next(LocalDate date, LocalDate anchor, String frequency, int days) {
    int months =
        switch (frequency) {
          case "MONTHLY" -> 1;
          case "QUARTERLY" -> 3;
          case "YEARLY" -> 12;
          default -> 0;
        };
    if (months > 0) {
      var m = YearMonth.from(date).plusMonths(months);
      return m.atDay(Math.min(anchor.getDayOfMonth(), m.lengthOfMonth()));
    }
    return date.plusDays(
        switch (frequency) {
          case "DAILY" -> 1;
          case "WEEKLY" -> 7;
          case "CUSTOM" -> days;
          default -> throw new IllegalArgumentException();
        });
  }

  public void generate(UUID u) {
    db.lock(u);
    LocalDate today = db.today(u), horizon = today.plusYears(1);
    for (var rule :
        db.rows(
            "select * from recurring_transactions where user_id=:u and not paused and"
                + " next_date<=:end order by next_date",
            "u",
            u,
            "end",
            horizon)) {
      LocalDate date = ((java.sql.Date) rule.get("next_date")).toLocalDate(),
          anchor = ((java.sql.Date) rule.get("start_date")).toLocalDate();
      int batch = 0;
      while (!date.isAfter(horizon) && batch++ < 512) {
        db.run(
            """
            insert into recurring_occurrences(user_id,rule_id,scheduled_date,title,type,amount,wallet_id,category_id)
            values(:u,:id,:d,:n,:t,:a,:w,:c) on conflict(rule_id,scheduled_date) do nothing
            """,
            "u",
            u,
            "id",
            rule.get("id"),
            "d",
            date,
            "n",
            rule.get("name"),
            "t",
            rule.get("type"),
            "a",
            rule.get("amount"),
            "w",
            rule.get("wallet_id"),
            "c",
            rule.get("category_id"));
        date = next(date, anchor, (String) rule.get("frequency"), (int) rule.get("interval_days"));
      }
      db.run(
          "update recurring_transactions set next_date=:d where user_id=:u and id=:id",
          "d",
          date,
          "u",
          u,
          "id",
          rule.get("id"));
    }
  }

  public void autoConfirm(UUID u, UUID id) {
    db.lock(u);
    if (!db.rows(
            "select o.id from recurring_occurrences o join recurring_transactions r on"
                + " r.id=o.rule_id where o.user_id=:u and o.id=:id and o.status='PENDING' and"
                + " r.auto_post and not r.paused",
            "u",
            u,
            "id",
            id)
        .isEmpty()) confirm(u, id);
  }

  public Map<String, Object> confirm(UUID u, UUID id) {
    db.lock(u);
    var r =
        db.row("select * from recurring_occurrences where user_id=:u and id=:id", "u", u, "id", id);
    if (r.get("status").equals("POSTED")) return Map.of("id", r.get("transaction_id"));
    require(r.get("status").equals("PENDING"), "This occurrence has been skipped");
    var day = ((java.sql.Date) r.get("scheduled_date")).toLocalDate();
    require(!day.isAfter(db.today(u)), "Confirm on or after the scheduled date");
    UUID tx =
        ledger.post(
            u,
            new Ledger.Entry(
                (String) r.get("type"),
                (String) r.get("title"),
                (BigDecimal) r.get("amount"),
                (UUID) r.get("wallet_id"),
                null,
                (UUID) r.get("category_id"),
                day,
                null,
                null,
                null,
                null,
                null),
            id,
            (UUID) r.get("rule_id"));
    db.run(
        "update recurring_occurrences set status='POSTED',transaction_id=:tx where user_id=:u and"
            + " id=:id",
        "tx",
        tx,
        "u",
        u,
        "id",
        id);
    return Map.of("id", tx);
  }

  public void remind(UUID u) {
    LocalDate day = db.today(u);
    for (var o :
        db.rows(
            "select o.* from recurring_occurrences o join recurring_transactions r on"
                + " r.id=o.rule_id where o.user_id=:u and not r.paused and o.status='PENDING' and"
                + " o.scheduled_date<=:end",
            "u",
            u,
            "end",
            day.plusDays(3))) {
      boolean late = ((java.sql.Date) o.get("scheduled_date")).toLocalDate().isBefore(day);
      String kind = late ? "OVERDUE" : "UPCOMING";
      notices.send(
          u,
          kind,
          o.get("title").toString(),
          (late ? "Overdue since " : "Scheduled for ") + o.get("scheduled_date"),
          "/recurring",
          o.get("id") + kind);
    }
  }
}
