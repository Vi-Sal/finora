package com.finora.dashboard;

import static com.finora.common.Db.require;

import com.finora.common.Db;
import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class Reports {
  public record Period(UUID user, LocalDate from, LocalDate to, String currency, UUID wallet) {}

  private final Db db;

  public Reports(Db db) {
    this.db = db;
  }

  public Period period(UUID u, Map<String, String> q) {
    var pref = db.row("select currency,cycle_start from user_preferences where user_id=:u", "u", u);
    LocalDate today = db.today(u), start = today.withDayOfMonth((int) pref.get("cycle_start"));
    if (start.isAfter(today)) start = start.minusMonths(1);
    LocalDate from = LocalDate.parse(q.getOrDefault("from", start.toString())),
        to = LocalDate.parse(q.getOrDefault("to", start.plusMonths(1).minusDays(1).toString()));
    String cur = q.getOrDefault("currency", pref.get("currency").toString());
    require(Set.of("USD", "KHR").contains(cur), "Select USD or KHR");
    require(
        !from.isAfter(to) && ChronoUnit.DAYS.between(from, to) <= 3660,
        "Choose a period of up to ten years");
    UUID wallet = q.getOrDefault("wallet", "").isBlank() ? null : UUID.fromString(q.get("wallet"));
    if (wallet != null)
      db.row("select id from wallets where user_id=:u and id=:w", "u", u, "w", wallet);
    return new Period(u, from, to, cur, wallet);
  }

  private Map<String, Object> params(Period p) {
    return db.args(
        "u",
        p.user(),
        "f",
        p.from(),
        "t",
        p.to(),
        "c",
        p.currency(),
        "w",
        p.wallet(),
        "rate",
        db.rate(p.user(), db.today(p.user())));
  }

  private String scope(Period p, String col) {
    return p.wallet() == null ? "" : " and " + col + "=:w ";
  }

  private Map<String, Object> row(Period p, String sql) {
    return db.jdbc.sql(sql).params(params(p)).query().singleRow();
  }

  private List<Map<String, Object>> rows(Period p, String sql) {
    return db.jdbc.sql(sql).params(params(p)).query().listOfRows();
  }

  public static String sum(String expr) {
    return "case when count(*)=count(" + expr + ") then coalesce(sum(" + expr + "),0::numeric) end";
  }

  private String fx(String value) {
    return sum("converted(" + value + ",a.currency,:c,a.historical_rate)");
  }

  private String activity(Period p) {
    return " from financial_activity a where a.user_id=:u and a.transaction_date between :f and :t "
        + scope(p, "a.wallet_id");
  }

  public static BigDecimal ratio(BigDecimal n, BigDecimal d) {
    return n == null || d == null || d.signum() == 0
        ? null
        : n.multiply(BigDecimal.valueOf(100)).divide(d, 2, RoundingMode.HALF_EVEN);
  }

  private BigDecimal subtract(Object first, Object... rest) {
    if (first == null) return null;
    BigDecimal result = (BigDecimal) first;
    for (var x : rest) {
      if (x == null) return null;
      result = result.subtract((BigDecimal) x);
    }
    return result;
  }

  public Map<String, Object> totals(Period p) {
    var m =
        new LinkedHashMap<>(
            row(
                p,
                "select " + fx("income") + " income," + fx("expense") + " expenses" + activity(p)));
    m.put("net", subtract(m.get("income"), m.get("expenses")));
    m.put(
        "savings",
        row(
                p,
                "select "
                    + sum("converted(s.signed_amount,g.currency,:c,s.historical_rate)")
                    + " n from saving_contributions s join saving_goals g on s.saving_goal_id=g.id"
                    + " where s.user_id=:u and s.contribution_date between :f and :t"
                    + scope(p, "s.wallet_id"))
            .get("n"));
    m.put("savings_rate", ratio((BigDecimal) m.get("net"), (BigDecimal) m.get("income")));
    m.put("allocation_rate", ratio((BigDecimal) m.get("savings"), (BigDecimal) m.get("income")));
    return m;
  }

  public Map<String, Object> summary(Period p) {
    var m = totals(p);
    m.putAll(
        row(
            p,
            "select "
                + sum("converted(balance,currency,:c,:rate)")
                + " balance,"
                + sum("converted(reserved,currency,:c,:rate)")
                + " reserved from wallet_balances where user_id=:u and liquid and not archived"
                + scope(p, "id")));
    m.put("available", subtract(m.get("balance"), m.get("reserved")));
    m.put(
        "obligations",
        row(
                p,
                "select "
                    + sum("converted(o.amount,w.currency,:c,:rate)")
                    + " n from recurring_occurrences o join wallets w on w.id=o.wallet_id join"
                    + " recurring_transactions r on r.id=o.rule_id where o.user_id=:u and not"
                    + " r.paused and w.liquid and o.type='EXPENSE' and o.status='PENDING' and"
                    + " o.scheduled_date<=:t"
                    + scope(p, "o.wallet_id"))
            .get("n"));
    var buffer =
        row(
                p,
                "select converted(safety_buffer,currency,:c,:rate) n from user_preferences where"
                    + " user_id=:u")
            .get("n");
    m.put("buffer", buffer);
    // A goal has no fixed funding wallet. Wallet-scoped reports omit unassigned commitments.
    Object planned =
        row(
                p,
                """
                select %s n from (select g.currency,least(greatest(0,g.target_amount-g.allocated),
                greatest(0,g.planned_amount*(case g.frequency when 'DAILY' then (:t::date-:f::date+1) when 'WEEKLY' then ceil((:t::date-:f::date+1)/7.0)
                else (extract(year from age(date_trunc('month',:t::date),date_trunc('month',:f::date)))*12+extract(month from age(date_trunc('month',:t::date),date_trunc('month',:f::date)))+1) end)
                -coalesce((select sum(signed_amount) from saving_contributions s where s.saving_goal_id=g.id and s.contribution_date between :f and :t),0))) commitment
                from goal_balances g where g.user_id=:u and g.status='ACTIVE' %s) x
                """
                    .formatted(
                        sum("converted(commitment,currency,:c,:rate)"),
                        scope(p, "g.linked_wallet_id")))
            .get("n");
    m.put("planned", planned);
    BigDecimal safe = subtract(m.get("available"), m.get("obligations"), planned, buffer);
    m.put("safe_to_spend", safe == null ? null : safe.max(BigDecimal.ZERO));
    long days =
        Math.max(
            1,
            ChronoUnit.DAYS.between(
                    db.today(p.user()).isAfter(p.from()) ? db.today(p.user()) : p.from(), p.to())
                + 1);
    m.put(
        "daily",
        safe == null
            ? null
            : safe.max(BigDecimal.ZERO).divide(BigDecimal.valueOf(days), 4, RoundingMode.DOWN));
    if (!db.rows(
            "select id from recurring_transactions where user_id=:u and not paused and"
                + " type='EXPENSE' and next_date<=:end limit 1",
            "u",
            p.user(),
            "end",
            p.to())
        .isEmpty()) {
      m.put("safe_to_spend", null);
      m.put("daily", null);
      m.put("obligations", null);
    }
    var priorEnd = p.from().minusDays(1);
    var priorStart =
        p.from().getDayOfMonth() == 1 && p.to().equals(YearMonth.from(p.to()).atEndOfMonth())
            ? p.from()
                .minusMonths(
                    ChronoUnit.MONTHS.between(YearMonth.from(p.from()), YearMonth.from(p.to())) + 1)
            : priorEnd.minusDays(ChronoUnit.DAYS.between(p.from(), p.to()));
    var previous = totals(new Period(p.user(), priorStart, priorEnd, p.currency(), p.wallet()));
    var closing =
        db.row(
            "select "
                + sum("converted(n,currency,:cur,:rate)")
                + " balance from (select w.currency,sum(e.signed_amount) n from transaction_entries"
                + " e join wallets w on w.id=e.wallet_id join transactions t on"
                + " t.id=e.transaction_id where e.user_id=:u and w.liquid and"
                + " t.transaction_date<=:end "
                + scope(p, "w.id")
                + " group by w.currency) x",
            "cur",
            p.currency(),
            "rate",
            db.rate(p.user(), priorEnd),
            "u",
            p.user(),
            "end",
            priorEnd,
            "w",
            p.wallet());
    previous.put("balance", closing.get("balance"));
    m.put("previous", previous);
    Map<String, Object> changes = new LinkedHashMap<>();
    for (String key : List.of("balance", "income", "expenses", "savings", "net", "savings_rate")) {
      BigDecimal old = (BigDecimal) previous.get(key), current = (BigDecimal) m.get(key);
      changes.put(
          key, current == null || old == null ? null : ratio(current.subtract(old), old.abs()));
    }
    m.put("changes", changes);
    m.put("currency", p.currency());
    m.put("from", p.from());
    m.put("to", p.to());
    var budgets =
        rows(
            p,
            """
            select converted(b.amount,b.currency,:c,:rate) cap,(select %s from financial_activity a where a.user_id=b.user_id and a.transaction_date between b.start_date and b.end_date) spent
            from budgets b where b.user_id=:u and not b.archived and b.category_id is null and b.start_date<=:f and b.end_date>=:t
            """
                .formatted(fx("expense")));
    m.put(
        "budget_remaining",
        p.wallet() == null && budgets.size() == 1
            ? subtract(budgets.getFirst().get("cap"), budgets.getFirst().get("spent"))
            : null);
    return m;
  }

  public List<Map<String, Object>> cash(Period p, boolean daily) {
    String unit = daily ? "day" : "month";
    return rows(
        p,
        "select date_trunc('"
            + unit
            + "',transaction_date)::date date,"
            + fx("income")
            + " income,"
            + fx("expense")
            + " expenses"
            + activity(p)
            + " group by 1 order by 1");
  }

  public List<Map<String, Object>> categories(Period p) {
    return rows(
        p,
        "select a.category_id,exists(select 1 from global_categories gc where gc.id=c.global_category_id and gc.created_by is null and gc.name=c.name) as builtin_category,coalesce(c.name,'Transfer fees') name,coalesce(c.color,'#8194af')"
            + " color,"
            + fx("expense")
            + " amount from financial_activity a left join categories c on c.id=a.category_id where"
            + " a.user_id=:u and a.transaction_date between :f and :t and a.expense<>0"
            + scope(p, "a.wallet_id")
            + " group by a.category_id,c.name,c.color,c.global_category_id order by amount desc nulls last");
  }

  public List<Map<String, Object>> trend(Period p) {
    return rows(
        p,
        """
        with movements as (
          select t.transaction_date date,w.currency,sum(e.signed_amount) n from transaction_entries e
          join transactions t on t.id=e.transaction_id join wallets w on w.id=e.wallet_id
          where e.user_id=:u and t.transaction_date<=:t %s group by 1,2
        ), days as (select d::date date from generate_series(:f::date,least(:t::date,(now() at time zone (select timezone from user_preferences where user_id=:u))::date),interval '1 day') d),
        amounts as (select date,cur,sum(coalesce((select sum(n) from movements m where m.currency=cur and
          (m.date=days.date or (days.date=:f and m.date<:f))),0)) over(partition by cur order by date) n
          from days cross join (values ('USD'::varchar),('KHR'::varchar)) currencies(cur))
        select date,%s balance from amounts group by date order by date
        """
            .formatted(
                (p.wallet() == null ? " and w.liquid " : scope(p, "w.id")),
                sum(
                    "converted(n,cur,:c,(select khr_per_usd from exchange_rates r where"
                        + " r.user_id=:u and r.effective_date<=amounts.date order by effective_date"
                        + " desc limit 1))")));
  }

  private static Map<String, Object> insight(String tone, String title, String body, String path) {
    var m = new LinkedHashMap<String, Object>();
    m.put("tone", tone);
    m.put("title", title);
    m.put("body", body);
    m.put("path", path);
    return m;
  }

  private static String pct(BigDecimal v) {
    return v.abs().setScale(0, RoundingMode.HALF_EVEN).toPlainString() + "%";
  }

  /**
   * Deterministic, data-backed insights. Each rule only fires when every value it relies on is
   * available, so a missing exchange rate never produces an unsupported statement.
   */
  public List<Map<String, Object>> insights(Period p) {
    return insights(p, summary(p));
  }

  /** Insights from an already computed summary (shared with the summary card through the cache). */
  public List<Map<String, Object>> insights(Period p, Map<String, Object> m) {
    List<Map<String, Object>> out = new ArrayList<>();
    @SuppressWarnings("unchecked")
    var changes = (Map<String, Object>) m.get("changes");
    @SuppressWarnings("unchecked")
    var previous = (Map<String, Object>) m.get("previous");

    // 1. Spending compared with the preceding comparable period.
    var spendChange = (BigDecimal) changes.get("expenses");
    if (spendChange != null && spendChange.abs().compareTo(BigDecimal.TEN) >= 0)
      out.add(
          spendChange.signum() > 0
              ? insight(
                  "warning",
                  "Spending increased",
                  "Expenses are " + pct(spendChange) + " higher than the previous period.",
                  "/analytics")
              : insight(
                  "positive",
                  "Spending decreased",
                  "Expenses are " + pct(spendChange) + " lower than the previous period.",
                  "/analytics"));

    // 2. Saving rate improvement (percentage points).
    var rate = (BigDecimal) m.get("savings_rate");
    var priorRate = (BigDecimal) previous.get("savings_rate");
    if (rate != null && priorRate != null) {
      var diff = rate.subtract(priorRate);
      if (diff.compareTo(BigDecimal.ONE) >= 0)
        out.add(
            insight(
                "positive",
                "Saving rate improved",
                "Your net saving rate rose by "
                    + diff.setScale(1, RoundingMode.HALF_EVEN).toPlainString()
                    + " percentage points to "
                    + rate.setScale(1, RoundingMode.HALF_EVEN).toPlainString()
                    + "%.",
                "/analytics"));
    }

    // 3. Largest expense category and its share.
    var cats = categories(p);
    var expenses = (BigDecimal) m.get("expenses");
    if (!cats.isEmpty()
        && cats.stream().allMatch(r -> r.get("amount") != null)
        && ((BigDecimal) cats.getFirst().get("amount")).signum() > 0) {
      var top = (BigDecimal) cats.getFirst().get("amount");
      var share = expenses == null ? null : ratio(top, expenses);
      out.add(
          insight(
              "info",
              "Largest expense category",
              cats.getFirst().get("name")
                  + (share == null
                      ? " accounts for the most spending in this period."
                      : " represents " + pct(share) + " of spending in this period."),
              "/transactions?category=" + Objects.toString(cats.getFirst().get("category_id"), "")));
    }

    // 4. Budgets at or above their alert threshold today.
    if (p.wallet() == null)
      for (var b :
          db.rows(
              com.finora.budget.Budgets.QUERY
                  + " and not b.archived and :d between b.start_date and b.end_date and"
                  + " round(100*a.spent/b.amount,2)>=b.threshold order by usage desc limit 3",
              "u",
              p.user(),
              "d",
              db.today(p.user()))) {
        var usage = (BigDecimal) b.get("usage");
        boolean over = usage.compareTo(BigDecimal.valueOf(100)) >= 0;
        out.add(
            insight(
                "warning",
                over ? "Budget exceeded" : "Budget approaching its limit",
                b.get("name") + " has used " + pct(usage) + " of its limit.",
                "/budgets"));
      }

    // 5. Goals behind schedule: the plan cannot cover the required monthly amount, or the date
    // has passed without reaching the target.
    for (var g :
        db.rows(
            """
            select name,required_monthly,target_date,days_remaining,
              planned_amount*(case frequency when 'DAILY' then 365/12.0 when 'WEEKLY' then 52/12.0 else 1 end) monthly_plan
            from (%s) d where status='ACTIVE' and remaining>0
            """
                .formatted(
                    "select g.*,greatest(0,target_amount-allocated) remaining,"
                        + "greatest(0,target_date-(now() at time zone p.timezone)::date) days_remaining,"
                        + "round(greatest(0,target_amount-allocated)/greatest(1,ceil((target_date-(now() at time zone p.timezone)::date)/30.4375)),4) required_monthly"
                        + " from goal_balances g join user_preferences p on p.user_id=g.user_id where g.user_id=:u"
                        + (p.wallet() == null ? "" : " and g.linked_wallet_id=:w")),
            "u",
            p.user(),
            "w",
            p.wallet())) {
      int days = ((Number) g.get("days_remaining")).intValue();
      var plan = (BigDecimal) g.get("monthly_plan");
      var required = (BigDecimal) g.get("required_monthly");
      if (days == 0)
        out.add(
            insight(
                "warning",
                "Saving goal past its date",
                g.get("name") + " reached its target date before the target amount.",
                "/savings"));
      else if (plan.signum() > 0 && plan.compareTo(required) < 0)
        out.add(
            insight(
                "warning",
                "Saving goal behind schedule",
                g.get("name") + " needs more than its planned contribution to finish on time.",
                "/savings"));
    }

    // 6. Upcoming bills against available cash.
    var obligations = (BigDecimal) m.get("obligations");
    var available = (BigDecimal) m.get("available");
    if (obligations != null && obligations.signum() > 0) {
      if (available != null && obligations.compareTo(available) > 0)
        out.add(
            insight(
                "warning",
                "Upcoming bills exceed available cash",
                "Pending payments due by the end of this period are larger than your unallocated"
                    + " balance.",
                "/recurring"));
      else
        out.add(
            insight(
                "info",
                "Upcoming payments",
                "Your safe-to-spend estimate already reserves funds for pending bills.",
                "/recurring"));
    }
    return out;
  }

  public List<Map<String, Object>> allocation(Period p) {
    return rows(
        p,
        "select name,color,id category_id,converted(balance,currency,:c,:rate) amount from"
            + " wallet_balances where user_id=:u and not archived and liquid"
            + scope(p, "id")
            + " order by amount desc nulls last");
  }
}
