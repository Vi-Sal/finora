package com.finora.financialhealth;

import com.finora.common.Db;
import com.finora.dashboard.Reports;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class HealthData {
  private final Db db;
  private final Reports reports;

  public HealthData(Db db, Reports reports) {
    this.db = db;
    this.reports = reports;
  }

  public record Observation(HealthPolicy.Inputs inputs, String currency, LocalDate start, LocalDate end,
      LocalDate valuedOn, BigDecimal currentRate, BigDecimal targetMonths, BigDecimal contribution) {}

  static BigDecimal amount(Map<String, Object> row, String key) {
    return (BigDecimal) row.get(key);
  }

  public Map<String, Object> settings(UUID user) {
    return db.row("""
        select coalesce(s.currency,p.currency) currency, coalesce(s.target_months,6) target_months,
          coalesce(s.debt_status,'UNKNOWN') debt_status,s.debt_payment,s.debt_currency,s.monthly_contribution,
          coalesce(s.emergency_confirmed,false) emergency_confirmed,
          coalesce(s.obligations_confirmed,false) obligations_confirmed,
          coalesce(s.weekly,false) weekly, coalesce(s.monthly,false) monthly
        from user_preferences p left join financial_health_settings s using(user_id) where p.user_id=:u
        """, "u", user);
  }

  public Observation read(UUID user, LocalDate day) {
    var start = day.minusDays(89);
    var settings = settings(user);
    String currency = settings.get("currency").toString();
    var totals = reports.totals(new Reports.Period(user,start,day,currency,null));
    var currentRate = db.rate(user,day);
    var args = db.args("u",user,"f",start,"t",day,"c",currency,"r",currentRate);
    var evidence = db.jdbc.sql("""
        select min(transaction_date) first_day, count(*) filter(where type='INCOME') incomes,
               count(*) filter(where type='EXPENSE') expenses
        from financial_activity where user_id=:u and transaction_date between :f and :t
          and type in ('INCOME','EXPENSE')
        """).params(args).query().singleRow();
    int days = evidence.get("first_day") == null ? 0 :
        (int) java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(evidence.get("first_day").toString()),day)+1;
    boolean hasIncome = ((Number)evidence.get("incomes")).longValue()>0;
    boolean hasExpenses = ((Number)evidence.get("expenses")).longValue()>0;
    BigDecimal income = hasIncome ? amount(totals,"income") : null;
    BigDecimal expenses = hasExpenses ? amount(totals,"expenses") : null;
    var monthly = db.jdbc.sql("""
        select %s income, %s expenses
        from financial_activity a
        where user_id=:u and transaction_date>=date_trunc('month',cast(:t as date))-interval '3 months'
          and transaction_date<date_trunc('month',cast(:t as date))
        group by date_trunc('month',transaction_date)
        having bool_or(type='INCOME') and bool_or(type='EXPENSE')
        """.formatted(historySum("income"),historySum("expense"))).params(args).query().listOfRows()
        .stream().filter(row -> row.get("income") != null && row.get("expenses") != null).toList();
    BigDecimal stability = monthly.size()<2 ? null : HealthPolicy.percent(
        HealthPolicy.n(monthly.stream().filter(row->amount(row,"income").compareTo(amount(row,"expenses"))>=0).count()),
        HealthPolicy.n(monthly.size()));
    var incomes = monthly.stream().map(row -> amount(row,"income")).sorted().toList();
    BigDecimal averageIncome = HealthPolicy.ratio(incomes.stream().reduce(BigDecimal.ZERO,BigDecimal::add),HealthPolicy.n(incomes.size()));
    BigDecimal predictability = incomes.size()<3 ? null : HealthPolicy.percent(incomes.getFirst(),incomes.getLast());
    var obligations = db.jdbc.sql("""
        select coalesce(count(*),0) count, %s amount
        from recurring_occurrences o join recurring_transactions r on r.id=o.rule_id
        join wallets w on w.id=o.wallet_id
        where o.user_id=:u and not r.paused and o.type='EXPENSE' and o.status='PENDING' and o.scheduled_date<=cast(:t as date)+30
        """.formatted(Reports.sum("converted(o.amount,w.currency,:c,:r)"))).params(args).query().singleRow();
    BigDecimal due = ((Number)obligations.get("count")).longValue()>0 || Boolean.TRUE.equals(settings.get("obligations_confirmed"))
        ? amount(obligations,"amount") : null;
    var liquidity = db.jdbc.sql("""
        select %s liquid from wallet_balances where user_id=:u and liquid and not archived
        """.formatted(Reports.sum("converted(balance-reserved,currency,:c,:r)"))).params(args).query().singleRow();

    var fund = db.jdbc.sql("""
        with designated as (
          select w.id,w.currency,w.balance-w.reserved unreserved
          from wallet_balances w join financial_health_wallets x on x.user_id=w.user_id and x.wallet_id=w.id
          where w.user_id=:u and w.liquid and not w.archived
        ), funding as (
          select currency,unreserved amount from designated
          union all
          select w.currency,c.signed_amount from saving_contributions c
          join financial_health_goals x on x.user_id=c.user_id and x.goal_id=c.saving_goal_id
          join wallet_balances w on w.id=c.wallet_id and w.user_id=c.user_id
          join saving_goals g on g.id=c.saving_goal_id and g.user_id=c.user_id and g.status<>'CANCELLED'
          where c.user_id=:u and w.liquid and not w.archived and c.contribution_date<=:t
        )
        select %s savings,
          exists(select 1 from financial_health_wallets where user_id=:u)
          or exists(select 1 from financial_health_goals where user_id=:u) configured
        from funding
        """.formatted(Reports.sum("converted(amount,currency,:c,:r)"))).params(args).query().singleRow();
    BigDecimal emergency = Boolean.TRUE.equals(fund.get("configured")) || Boolean.TRUE.equals(settings.get("emergency_confirmed"))
        ? amount(fund,"savings") : null;
    var essentials = db.jdbc.sql("""
        select %s total from financial_activity a
        join financial_health_essentials x on x.user_id=a.user_id and x.category_id=a.category_id
        where a.user_id=:u and a.transaction_date between :f and :t and a.expense<>0
        """.formatted(historySum("expense"))).params(args).query().singleRow();
    BigDecimal essentialMonthly = days<30 ? null : HealthPolicy.ratio(amount(essentials,"total"),HealthPolicy.ratio(HealthPolicy.n(days),HealthPolicy.n(30)));

    var reviews = db.row("""
        select count(*) count, count(*) filter (where complete) complete,
          count(*) filter (where obligations_reviewed) obligations,
          count(*) filter (where savings_reviewed) savings
        from (
          select bool_or(complete) complete,bool_or(obligations_reviewed) obligations_reviewed,
                 bool_or(savings_reviewed) savings_reviewed
          from financial_health_reviews where user_id=:u and period_end between :f and :t
          group by date_trunc('month',period_end)
        ) monthly_reviews
        ""","u",user,"f",start,"t",day);
    var count = HealthPolicy.n(((Number)reviews.get("count")).longValue());
    BigDecimal consistency = count.signum()==0 ? null : HealthPolicy.weighted(60,new int[]{30,30,20,20},
        HealthPolicy.percent(count.min(HealthPolicy.n(3)),HealthPolicy.n(3)),
        reviewRate(reviews,"complete",count), due == null || due.signum()==0 ? null : reviewRate(reviews,"obligations",count),
        reviewRate(reviews,"savings",count));
    BigDecimal debt = amount(settings,"debt_payment");
    if (debt != null) debt = db.jdbc.sql("select converted(:n,:src,:dst,:rate)")
        .params(db.args("n",debt,"src",settings.get("debt_currency"),"dst",currency,"rate",currentRate))
        .query(BigDecimal.class).optional().orElse(null);
    return new Observation(new HealthPolicy.Inputs(income,expenses,amount(budget(user,start,day),"utilization"),
        emergency,essentialMonthly,amount(liquidity,"liquid"),due,stability,predictability,
        settings.get("debt_status").toString(),debt,averageIncome,consistency,days,
        ((Number)reviews.get("complete")).longValue()>=3),currency,start,day,day,currentRate,
        amount(settings,"target_months"),amount(settings,"monthly_contribution"));
  }

  private Map<String,Object> budget(UUID user, LocalDate start, LocalDate day) {
    // Select one completed period to avoid overlap; an overall budget supersedes categories.
    return db.row("""
        with latest as (
          select start_date,end_date from budgets where user_id=:u and not archived
            and start_date>=:f and end_date<:t order by end_date desc,(end_date-start_date) desc,id limit 1
        ), scoped as (
          select distinct on (b.category_id) b.* from budgets b join latest l using(start_date,end_date)
          where b.user_id=:u and not b.archived
            and (exists(select 1 from financial_activity a where a.user_id=:u and a.type='EXPENSE'
              and a.transaction_date between l.start_date and l.end_date)
            or exists(select 1 from financial_health_reviews r where r.user_id=:u and r.complete
              and r.period_end=l.end_date))
          order by b.category_id,b.created_at desc,b.id
        ), measured as (
          select b.amount,b.currency,%s spent from scoped b
          left join lateral (
            select a.expense,a.currency,a.historical_rate from financial_activity a
            where a.user_id=:u and a.transaction_date between b.start_date and b.end_date
              and a.expense<>0 and (b.category_id is null or b.category_id=a.category_id)
          ) a on true
          where b.category_id is null or not exists(select 1 from scoped where category_id is null)
          group by b.id,b.amount,b.currency
        )
        select case when count(*)=count(spent) and count(distinct currency)=1
            then 100*sum(spent)/nullif(sum(amount),0) end utilization
        from measured
        """.formatted(Reports.sum("case when a.expense is null then 0 else converted(a.expense,a.currency,b.currency,a.historical_rate) end")),
        "u",user,"f",start,"t",day);
  }

  private static String historySum(String field) {
    return Reports.sum("converted(a."+field+",a.currency,:c,a.historical_rate)");
  }

  private static BigDecimal reviewRate(Map<String,Object> reviews,String key,BigDecimal count) {
    return HealthPolicy.percent(HealthPolicy.n(((Number)reviews.get(key)).longValue()),count);
  }
}
