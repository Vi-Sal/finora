package com.finora.recurring;

import static com.finora.common.Db.*;

import com.finora.common.Db;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Transactional
public class Recurring {
  private final Db db;
  private final Recurrence service;

  public Recurring(Db db, Recurrence service) {
    this.db = db;
    this.service = service;
  }

  public record Rule(
      @NotBlank @Size(max = 100) String name,
      @Pattern(regexp = "INCOME|EXPENSE") @NotNull String type,
      @NotNull UUID wallet_id,
      @NotNull UUID category_id,
      @Positive @NotNull BigDecimal amount,
      @NotNull
          @Pattern(
              regexp = "DAILY|WEEKLY|MONTHLY|QUARTERLY|YEARLY|CUSTOM",
              message = "Select a supported frequency")
          String frequency,
      @NotNull LocalDate start_date,
      @Positive Integer interval_days,
      boolean auto_post) {}

  private Map<String, Object> params(Rule r) {
    UUID u = db.user();
    db.lock(u);
    db.row(
        "select id from wallets where user_id=:u and id=:id and not archived",
        "u",
        u,
        "id",
        r.wallet_id());
    db.row(
        "select id from categories where user_id=:u and id=:id and type=:t and not archived",
        "u",
        u,
        "id",
        r.category_id(),
        "t",
        r.type());
    return db.args(
        "u",
        u,
        "n",
        r.name(),
        "t",
        r.type(),
        "w",
        r.wallet_id(),
        "c",
        r.category_id(),
        "a",
        money(r.amount(), true),
        "f",
        r.frequency(),
        "i",
        Objects.requireNonNullElse(r.interval_days(), 1),
        "d",
        r.start_date(),
        "auto",
        r.auto_post());
  }

  @GetMapping("/recurring-transactions")
  public List<Map<String, Object>> list() {
    return db.rows(
        "select r.*,w.currency,w.name wallet_name from recurring_transactions r join wallets w on"
            + " w.id=r.wallet_id where r.user_id=:u order by r.paused,r.name",
        "u",
        db.user());
  }

  @PostMapping("/recurring-transactions")
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, UUID> create(@Valid @RequestBody Rule r) {
    var id =
        db.jdbc
            .sql(
                "insert into"
                    + " recurring_transactions(user_id,name,type,wallet_id,category_id,amount,frequency,interval_days,start_date,next_date,auto_post)"
                    + " values(:u,:n,:t,:w,:c,:a,:f,:i,:d,:d,:auto) returning id")
            .params(params(r))
            .query(UUID.class)
            .single();
    service.generate(db.user());
    return Map.of("id", id);
  }

  @PutMapping("/recurring-transactions/{id}")
  public void edit(@PathVariable UUID id, @Valid @RequestBody Rule r) {
    var p = params(r);
    p.put("id", id);
    UUID u = db.user();
    LocalDate today = db.today(u);
    db.run(
        "delete from recurring_occurrences where user_id=:u and rule_id=:id and scheduled_date>=:d"
            + " and status='PENDING'",
        "u",
        u,
        "id",
        id,
        "d",
        today);
    var start = r.start_date();
    while (start.isBefore(today))
      start =
          Recurrence.next(
              start,
              r.start_date(),
              r.frequency(),
              Objects.requireNonNullElse(r.interval_days(), 1));
    p.put("next", start);
    changed(
        db.jdbc
            .sql(
                "update recurring_transactions set"
                    + " name=:n,type=:t,wallet_id=:w,category_id=:c,amount=:a,frequency=:f,interval_days=:i,start_date=:d,next_date=:next,auto_post=:auto,updated_at=now()"
                    + " where user_id=:u and id=:id")
            .params(p)
            .update());
    service.generate(u);
  }

  @PostMapping("/recurring-transactions/{id}/pause")
  public void pause(@PathVariable UUID id) {
    UUID u = db.user();
    db.lock(u);
    changed(
        db.run(
            "update recurring_transactions set paused=true where user_id=:u and id=:id",
            "u",
            u,
            "id",
            id));
  }

  @PostMapping("/recurring-transactions/{id}/resume")
  public void resume(@PathVariable UUID id) {
    UUID u = db.user();
    db.lock(u);
    var row =
        db.row(
            "select * from recurring_transactions where user_id=:u and id=:id", "u", u, "id", id);
    require(Boolean.TRUE.equals(row.get("paused")), "Rule is already active");
    LocalDate today = db.today(u);
    db.run(
        "update recurring_occurrences set status='SKIPPED' where user_id=:u and rule_id=:id and"
            + " status='PENDING' and scheduled_date<:today",
        "u",
        u,
        "id",
        id,
        "today",
        today);
    LocalDate d = ((java.sql.Date) row.get("next_date")).toLocalDate(),
        anchor = ((java.sql.Date) row.get("start_date")).toLocalDate();
    while (d.isBefore(today))
      d = Recurrence.next(d, anchor, (String) row.get("frequency"), (int) row.get("interval_days"));
    db.run(
        "update recurring_transactions set paused=false,next_date=:d where user_id=:u and id=:id",
        "u",
        u,
        "id",
        id,
        "d",
        d);
    service.generate(u);
  }

  @GetMapping("/recurring-transactions/upcoming")
  public List<Map<String, Object>> upcoming() {
    return db.rows(
        "select o.*,w.currency from recurring_occurrences o join wallets w on w.id=o.wallet_id join"
            + " recurring_transactions r on r.id=o.rule_id where o.user_id=:u and not r.paused and"
            + " o.status='PENDING' order by o.scheduled_date limit 200",
        "u",
        db.user());
  }

  @GetMapping("/recurring-transactions/{id}/history")
  public List<Map<String, Object>> history(@PathVariable UUID id) {
    return db.rows(
        "select * from recurring_occurrences where user_id=:u and rule_id=:id and status<>'PENDING'"
            + " order by scheduled_date desc",
        "u",
        db.user(),
        "id",
        id);
  }

  @PostMapping("/recurring-occurrences/{id}/confirm")
  public Map<String, Object> confirm(@PathVariable UUID id) {
    return service.confirm(db.user(), id);
  }

  @PostMapping("/recurring-occurrences/{id}/skip")
  public void skip(@PathVariable UUID id) {
    UUID u = db.user();
    db.lock(u);
    changed(
        db.run(
            "update recurring_occurrences set status='SKIPPED' where user_id=:u and id=:id and"
                + " status='PENDING'",
            "u",
            u,
            "id",
            id));
  }
}
