package com.finora.budget;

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
@RequestMapping("/api/v1/budgets")
@Transactional
public class Budgets {
  private final Db db;

  public Budgets(Db db) {
    this.db = db;
  }

  public record Budget(
      @NotBlank @Size(max = 100) String name,
      UUID category_id,
      @NotNull @Pattern(regexp = "USD|KHR", message = "Select USD or KHR") String currency,
      @NotNull @Positive BigDecimal amount,
      @NotNull LocalDate start_date,
      @NotNull LocalDate end_date,
      @DecimalMin(value = "1", message = "Use an alert threshold of 1–100%")
          @DecimalMax(value = "100", message = "Use an alert threshold of 1–100%")
          BigDecimal threshold,
      boolean rollover) {}

  public static final String QUERY =
      """
      select b.*,c.name category_name,exists(select 1 from global_categories gc where gc.id=c.global_category_id and gc.created_by is null and gc.name=c.name) as builtin_category,a.spent,prior.spent prior_spent,b.amount-a.spent remaining, greatest(0,b.end_date-greatest(b.start_date,(now() at time zone p.timezone)::date)+1) days_remaining, case when a.spent is not null then round(greatest(0,b.amount-a.spent)/nullif(greatest(0,b.end_date-greatest(b.start_date,(now() at time zone p.timezone)::date)+1),0),4) end daily_limit,round(100*a.spent/b.amount,2) usage from budgets b
      join user_preferences p on p.user_id=b.user_id left join categories c on b.category_id=c.id
      cross join lateral (select case when count(*)=count(converted(t.expense,t.currency,b.currency,t.historical_rate))
      then coalesce(sum(converted(t.expense,t.currency,b.currency,t.historical_rate)),0) end spent from financial_activity t
      where t.user_id=b.user_id and t.expense<>0 and t.transaction_date between b.start_date and b.end_date and (b.category_id is null or b.category_id=t.category_id)) a
      cross join lateral (
        select case when count(*)=count(converted(t.expense,t.currency,b.currency,t.historical_rate))
        then coalesce(sum(converted(t.expense,t.currency,b.currency,t.historical_rate)),0) end spent from financial_activity t
        where t.user_id=b.user_id and t.expense<>0 and (b.category_id is null or b.category_id=t.category_id)
        and t.transaction_date>=case when extract(day from b.start_date)=1 and b.end_date=(b.start_date+interval '1 month - 1 day')::date
        then (b.start_date-interval '1 month')::date else b.start_date-(b.end_date-b.start_date+1) end
        and t.transaction_date<b.start_date
      ) prior
      where b.user_id=:u
      """;

  @GetMapping({"", "/summary"})
  public List<Map<String, Object>> list() {
    return db.rows(QUERY + " order by b.archived,b.start_date desc,b.name", "u", db.user());
  }

  @GetMapping("/{id}")
  public Map<String, Object> get(@PathVariable UUID id) {
    return db.row(QUERY + " and b.id=:id", "u", db.user(), "id", id);
  }

  private Map<String, Object> params(Budget b) {
    UUID u = db.user();
    require(!b.end_date().isBefore(b.start_date()), "End date must follow start");
    if (b.category_id() != null)
      db.row(
          "select id from categories where user_id=:u and id=:c and type='EXPENSE' and not"
              + " archived",
          "u",
          u,
          "c",
          b.category_id());
    return db.args(
        "u",
        u,
        "n",
        b.name(),
        "c",
        b.category_id(),
        "cur",
        b.currency(),
        "a",
        money(b.amount(), true),
        "s",
        b.start_date(),
        "e",
        b.end_date(),
        "t",
        Objects.requireNonNullElse(b.threshold(), new BigDecimal("80")),
        "r",
        b.rollover());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, UUID> create(@Valid @RequestBody Budget b) {
    return Map.of(
        "id",
        db.jdbc
            .sql(
                "insert into"
                    + " budgets(user_id,name,category_id,currency,amount,start_date,end_date,threshold,rollover)"
                    + " values(:u,:n,:c,:cur,:a,:s,:e,:t,:r) returning id")
            .params(params(b))
            .query(UUID.class)
            .single());
  }

  @PutMapping("/{id}")
  public Map<String, Object> edit(@PathVariable UUID id, @Valid @RequestBody Budget b) {
    var p = params(b);
    p.put("id", id);
    changed(
        db.jdbc
            .sql(
                "update budgets set"
                    + " name=:n,category_id=:c,currency=:cur,amount=:a,start_date=:s,end_date=:e,threshold=:t,rollover=:r,updated_at=now()"
                    + " where user_id=:u and id=:id")
            .params(p)
            .update());
    return get(id);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void archive(@PathVariable UUID id) {
    changed(
        db.run(
            "update budgets set archived=true where user_id=:u and id=:id",
            "u",
            db.user(),
            "id",
            id));
  }

  @PostMapping("/{id}/duplicate")
  public Map<String, UUID> duplicate(@PathVariable UUID id) {
    var b = get(id);
    LocalDate start = ((java.sql.Date) b.get("start_date")).toLocalDate(),
        end = ((java.sql.Date) b.get("end_date")).toLocalDate();
    BigDecimal amount = (BigDecimal) b.get("amount");
    if (Boolean.TRUE.equals(b.get("rollover"))) {
      require(b.get("remaining") != null, "A historical conversion is missing");
      amount = amount.add(((BigDecimal) b.get("remaining")).max(BigDecimal.ZERO));
    }
    LocalDate nextEnd =
        end.equals(YearMonth.from(end).atEndOfMonth())
            ? YearMonth.from(end.plusMonths(1)).atEndOfMonth()
            : end.plusMonths(1);
    return create(
        new Budget(
            (String) b.get("name"),
            (UUID) b.get("category_id"),
            (String) b.get("currency"),
            amount,
            start.plusMonths(1),
            nextEnd,
            (BigDecimal) b.get("threshold"),
            (boolean) b.get("rollover")));
  }
}
