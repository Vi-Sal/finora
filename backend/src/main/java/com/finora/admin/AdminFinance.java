package com.finora.admin;

import static com.finora.admin.AdminSupport.*;

import com.finora.common.Db;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only financial intelligence for the administrator. SQL aggregation only, inside read-only
 * transactions, using the same definitions as the personal dashboards: income and expenses from the
 * financial_activity view (transfers excluded, refunds net their parent, fees are expenses),
 * balances from wallet_balances, savings from saving_contributions. Currencies are always reported
 * separately and never added together. Values are user-recorded, not verified bank balances.
 * No financial write service is injected here.
 */
@RestController
@RequestMapping("/api/v1/admin")
@Transactional(readOnly = true)
public class AdminFinance {
  private static final Set<String> METRICS = Set.of("balance", "income", "expenses", "savings", "net", "transactions");

  private final Db db;
  private final AdminSupport support;
  private final AdminAudit audit;
  private final AdminCache cache;

  public AdminFinance(Db db, AdminSupport support, AdminAudit audit, AdminCache cache) {
    this.db = db;
    this.support = support;
    this.audit = audit;
    this.cache = cache;
  }

  /** Users counted in platform analytics: USER role and the requested statuses. */
  private static final String SCOPE =
      "(select u.id from users u join user_roles ur on ur.user_id=u.id and ur.role_id=1 where u.status in (:statuses))";

  // ------------------------------------------------------------------ platform overview (per currency)

  public List<Map<String, Object>> overview(LocalDate from, LocalDate to, List<String> statuses) {
    var byCur = new TreeMap<String, Map<String, Object>>();
    for (String c : List.of("USD", "KHR")) {
      var m = new LinkedHashMap<String, Object>();
      m.put("currency", c);
      for (String k : List.of("balance", "wallets", "income", "expenses", "net", "savings", "transactions", "average_transaction", "users_with_activity"))
        m.put(k, k.equals("wallets") || k.equals("transactions") || k.equals("users_with_activity") ? 0L : BigDecimal.ZERO);
      byCur.put(c, m);
    }
    for (var r : db.rows(
        "select currency,coalesce(sum(balance),0) balance,count(*) wallets from wallet_balances where not archived and user_id in "
            + SCOPE + " group by currency",
        "statuses", statuses)) {
      var m = byCur.get((String) r.get("currency"));
      if (m == null) continue;
      m.put("balance", r.get("balance"));
      m.put("wallets", r.get("wallets"));
    }
    for (var r : db.rows(
        """
        select currency,coalesce(sum(income),0) income,coalesce(sum(expense),0) expenses,
          count(*) filter (where type not in ('OPENING','ADJUSTMENT')) transactions,
          coalesce(avg(amount) filter (where type in ('INCOME','EXPENSE','FEE')),0) average_transaction,
          count(distinct user_id) users_with_activity
        from financial_activity where transaction_date between :f and :t and user_id in """ + SCOPE + " group by currency",
        "f", from, "t", to, "statuses", statuses)) {
      var m = byCur.get((String) r.get("currency"));
      if (m == null) continue;
      m.put("income", r.get("income"));
      m.put("expenses", r.get("expenses"));
      m.put("net", ((BigDecimal) r.get("income")).subtract((BigDecimal) r.get("expenses")));
      m.put("transactions", r.get("transactions"));
      m.put("average_transaction", ((BigDecimal) r.get("average_transaction")).setScale(2, java.math.RoundingMode.HALF_EVEN));
      m.put("users_with_activity", r.get("users_with_activity"));
    }
    for (var r : db.rows(
        """
        select g.currency,coalesce(sum(c.signed_amount),0) savings from saving_contributions c join saving_goals g on g.id=c.saving_goal_id
        where c.contribution_date between :f and :t and c.user_id in """ + SCOPE + " group by g.currency",
        "f", from, "t", to, "statuses", statuses)) {
      var m = byCur.get((String) r.get("currency"));
      if (m != null) m.put("savings", r.get("savings"));
    }
    return new ArrayList<>(byCur.values());
  }

  @GetMapping("/analytics/overview")
  @PreAuthorize("hasAuthority('FINANCE_ANALYTICS_VIEW')")
  public Map<String, Object> overviewApi(@RequestParam Map<String, String> q) {
    var r = support.range(q);
    var statuses = statuses(q);
    return cache.get("overview:" + r[0] + r[1] + statuses, () -> Map.of(
        "from", r[0].toString(), "to", r[1].toString(), "currencies", overview(r[0], r[1], statuses),
        "note", "User-recorded values per currency; USD and KHR are never added together."));
  }

  // ------------------------------------------------------------------ rankings

  @GetMapping("/analytics/rankings")
  @PreAuthorize("hasAuthority('FINANCE_RANKINGS_VIEW')")
  public Map<String, Object> rankings(@RequestParam Map<String, String> q) {
    String metric = q.getOrDefault("metric", "balance");
    if (!METRICS.contains(metric)) throw bad("Unknown ranking metric.");
    String currency = currency(q);
    int limit = Math.max(1, Math.min(support.maxRanking, parse(q.get("limit"), 10)));
    var r = support.range(q);
    var statuses = statuses(q);
    String value =
        switch (metric) {
          case "balance" -> "select user_id,sum(balance) v,0::bigint n from wallet_balances where not archived and currency=:c group by user_id";
          case "savings" -> """
              select c.user_id,sum(c.signed_amount) v,count(*) n from saving_contributions c join saving_goals g on g.id=c.saving_goal_id
              where g.currency=:c and c.contribution_date between :f and :t group by c.user_id""";
          case "income" -> "select user_id,sum(income) v,count(*) filter (where income<>0) n from financial_activity where currency=:c and transaction_date between :f and :t group by user_id";
          case "expenses" -> "select user_id,sum(expense) v,count(*) filter (where expense<>0) n from financial_activity where currency=:c and transaction_date between :f and :t group by user_id";
          case "net" -> "select user_id,sum(income)-sum(expense) v,count(*) n from financial_activity where currency=:c and transaction_date between :f and :t group by user_id";
          default -> "select user_id,count(*)::numeric v,count(*) n from financial_activity where currency=:c and transaction_date between :f and :t and type not in ('OPENING','ADJUSTMENT') group by user_id";
        };
    var rows = db.rows(
        "select x.user_id,x.v,x.n,u.full_name,u.username,u.status from (" + value + ") x join users u on u.id=x.user_id"
            + " where x.user_id in " + SCOPE + " and x.v is not null order by x.v desc, u.username limit :limit",
        "c", currency, "f", r[0], "t", r[1], "statuses", statuses, "limit", limit);
    var out = new ArrayList<Map<String, Object>>();
    int rank = 0;
    for (var row : rows) {
      var m = new LinkedHashMap<String, Object>();
      m.put("rank", ++rank);
      m.put("user_id", row.get("user_id"));
      m.put("full_name", row.get("full_name"));
      m.put("username", row.get("username"));
      m.put("status", row.get("status"));
      m.put("value", row.get("v"));
      m.put("currency", metric.equals("transactions") ? null : currency);
      m.put("transaction_count", row.get("n"));
      out.add(m);
    }
    audit.success("FINANCIAL_RANKINGS_VIEWED", "FINANCE", null, null, null, Map.of("metric", metric, "currency", currency, "limit", limit));
    return Map.of("metric", metric, "currency", currency, "from", r[0].toString(), "to", r[1].toString(),
        "label", label(metric), "items", out, "period_applies", !metric.equals("balance"));
  }

  private static String label(String metric) {
    return switch (metric) {
      case "balance" -> "Highest recorded balance";
      case "income" -> "Highest recorded income";
      case "expenses" -> "Highest recorded expenses";
      case "savings" -> "Highest savings allocations";
      case "net" -> "Highest recorded net cash flow";
      default -> "Most transactions";
    };
  }

  private static int parse(String v, int d) {
    try {
      return v == null ? d : Integer.parseInt(v);
    } catch (NumberFormatException e) {
      return d;
    }
  }

  // ------------------------------------------------------------------ trends and distributions

  public List<Map<String, Object>> incomeExpenses(String currency, LocalDate from, LocalDate to, List<String> statuses, String group) {
    String unit = group.equals("month") ? "month" : group.equals("week") ? "week" : "day";
    return db.rows(
        """
        select date_trunc(:g, transaction_date)::date as period,coalesce(sum(income),0) income,coalesce(sum(expense),0) expenses,
          coalesce(sum(income),0)-coalesce(sum(expense),0) net,count(*) filter (where type not in ('OPENING','ADJUSTMENT')) transactions
        from financial_activity where currency=:c and transaction_date between :f and :t and user_id in """ + SCOPE
            + " group by 1 order by 1",
        "g", unit, "c", currency, "f", from, "t", to, "statuses", statuses);
  }

  @GetMapping("/analytics/income-expenses")
  @PreAuthorize("hasAuthority('FINANCE_ANALYTICS_VIEW')")
  public Map<String, Object> incomeExpensesApi(@RequestParam Map<String, String> q) {
    var r = support.range(q);
    String c = currency(q), g = q.getOrDefault("group", "day");
    var statuses = statuses(q);
    return cache.get("ie:" + c + r[0] + r[1] + g + statuses, () -> incomeExpenses(c, r[0], r[1], statuses, g));
  }

  @GetMapping("/analytics/currencies")
  @PreAuthorize("hasAuthority('FINANCE_ANALYTICS_VIEW')")
  public Map<String, Object> currencies(@RequestParam Map<String, String> q) {
    var statuses = statuses(q);
    return cache.get("cur:" + statuses, () -> db.rows(
        """
        select w.currency,count(distinct w.user_id) users,count(*) wallets,coalesce(sum(w.balance),0) balance
        from wallet_balances w where not w.archived and w.user_id in """ + SCOPE + " group by w.currency order by w.currency",
        "statuses", statuses));
  }

  @GetMapping("/analytics/categories")
  @PreAuthorize("hasAuthority('FINANCE_ANALYTICS_VIEW')")
  public Map<String, Object> categories(@RequestParam Map<String, String> q) {
    var r = support.range(q);
    String c = currency(q);
    var statuses = statuses(q);
    // Category names only, aggregated across users (no titles, notes or merchants).
    return cache.get("cat:" + c + r[0] + r[1] + statuses, () -> db.rows(
        """
        select coalesce(k.name,'Uncategorised') name,sum(a.expense) amount,count(*) transactions
        from financial_activity a left join categories k on k.id=a.category_id
        where a.currency=:c and a.expense<>0 and a.transaction_date between :f and :t and a.user_id in """ + SCOPE
            + " group by 1 order by 2 desc limit 12",
        "c", c, "f", r[0], "t", r[1], "statuses", statuses));
  }

  @GetMapping("/analytics/user-growth")
  @PreAuthorize("hasAuthority('PLATFORM_ANALYTICS_VIEW')")
  public Map<String, Object> userGrowth(@RequestParam Map<String, String> q) {
    var r = support.range(q);
    return cache.get("growth:" + r[0] + r[1], () -> growth(r[0], r[1]));
  }

  public Map<String, Object> growth(LocalDate from, LocalDate to) {
    var args = new Object[] {"f", from, "t", to, "tz", support.tz()};
    var registrations = db.rows(
        """
        select (u.created_at at time zone :tz)::date as day,count(*) users from users u join user_roles ur on ur.user_id=u.id and ur.role_id=1
        where (u.created_at at time zone :tz)::date between :f and :t group by 1 order by 1
        """, args);
    var active = db.rows(
        """
        select (l.created_at at time zone :tz)::date as day,count(distinct l.user_id) users from audit_logs l
        join user_roles ur on ur.user_id=l.user_id and ur.role_id=1
        where (l.created_at at time zone :tz)::date between :f and :t
          and l.action in ('SIGNED_IN','TRANSACTION_POSTED','TRANSACTION_EDITED','TRANSACTION_DELETED','TRANSFER','ADJUSTMENT')
        group by 1 order by 1
        """, args);
    var telegram = db.rows(
        """
        select (a.linked_at at time zone :tz)::date as day,count(*) linked from telegram_accounts a
        join user_roles ur on ur.user_id=a.user_id and ur.role_id=1
        where (a.linked_at at time zone :tz)::date between :f and :t group by 1 order by 1
        """, args);
    var transactions = db.rows(
        """
        select t.transaction_date as day,count(*) transactions from transactions t join user_roles ur on ur.user_id=t.user_id and ur.role_id=1
        where t.status='POSTED' and t.type not in ('OPENING','ADJUSTMENT') and t.transaction_date between :f and :t group by 1 order by 1
        """, "f", from, "t", to);
    return Map.of("registrations", registrations, "active_users", active, "telegram_links", telegram, "transactions", transactions);
  }

  @GetMapping("/analytics/feature-adoption")
  @PreAuthorize("hasAuthority('PLATFORM_ANALYTICS_VIEW')")
  public Map<String, Object> featureAdoption(@RequestParam Map<String, String> q) {
    var statuses = statuses(q);
    return cache.get("adoption:" + statuses, () -> db.row(
        """
        select count(*) users,
          count(*) filter (where exists (select 1 from wallets w where w.user_id=s.id)) wallets,
          count(*) filter (where exists (select 1 from transactions t where t.user_id=s.id and t.type not in ('OPENING','ADJUSTMENT'))) transactions,
          count(*) filter (where exists (select 1 from budgets b where b.user_id=s.id)) budgets,
          count(*) filter (where exists (select 1 from saving_goals g where g.user_id=s.id)) saving_goals,
          count(*) filter (where exists (select 1 from recurring_transactions r where r.user_id=s.id)) recurring,
          count(*) filter (where exists (select 1 from telegram_accounts a where a.user_id=s.id and a.status<>'DISCONNECTED')) telegram,
          count(*) filter (where exists (select 1 from users p where p.id=s.id and p.phone_number is not null)) phone
        from """ + SCOPE + " s",
        "statuses", statuses));
  }

  // ------------------------------------------------------------------ one user's summary (audited)

  @GetMapping("/users/{id}/financial-summary")
  @PreAuthorize("hasAuthority('FINANCE_USER_SUMMARY_VIEW')")
  public Map<String, Object> userSummary(@PathVariable UUID id, @RequestParam Map<String, String> q) {
    support.target(id);
    // Default: the last ten years (all practical history) up to today.
    var r = support.range(Map.of("from", q.getOrDefault("from", support.today().minusYears(10).plusDays(1).toString()),
        "to", q.getOrDefault("to", support.today().toString())));
    var byCur = new ArrayList<Map<String, Object>>();
    for (String c : List.of("USD", "KHR")) {
      var m = new LinkedHashMap<String, Object>();
      m.put("currency", c);
      var w = db.row("select coalesce(sum(balance),0) balance,count(*) wallets from wallet_balances where user_id=:u and currency=:c and not archived", "u", id, "c", c);
      var a = db.row(
          """
          select coalesce(sum(income),0) income,coalesce(sum(expense),0) expenses,
            count(*) filter (where type not in ('OPENING','ADJUSTMENT')) transactions
          from financial_activity where user_id=:u and currency=:c and transaction_date between :f and :t
          """,
          "u", id, "c", c, "f", r[0], "t", r[1]);
      var s = db.row(
          "select coalesce(sum(c.signed_amount),0) savings from saving_contributions c join saving_goals g on g.id=c.saving_goal_id where c.user_id=:u and g.currency=:c and c.contribution_date between :f and :t",
          "u", id, "c", c, "f", r[0], "t", r[1]);
      m.putAll(w);
      m.putAll(a);
      m.put("net", ((BigDecimal) a.get("income")).subtract((BigDecimal) a.get("expenses")));
      m.putAll(s);
      byCur.add(m);
    }
    var counts = db.row(
        "select (select count(*) from budgets where user_id=:u) budgets,(select count(*) from saving_goals where user_id=:u) saving_goals,(select count(*) from wallets where user_id=:u) wallets",
        "u", id);
    var trends = db.rows(
        """
        select date_trunc('month',transaction_date)::date as month,currency,coalesce(sum(income),0) income,coalesce(sum(expense),0) expenses
        from financial_activity where user_id=:u and transaction_date >= (date_trunc('month', :today::date) - interval '11 months')::date
        group by 1,2 order by 1,2
        """,
        "u", id, "today", support.today());
    audit.success("USER_FINANCIAL_SUMMARY_VIEWED", "FINANCE", id, null, null, null);
    return Map.of("read_only", true, "from", r[0].toString(), "to", r[1].toString(), "currencies", byCur,
        "counts", counts, "monthly", trends,
        "note", "User-recorded values per currency. Aggregates only: no transaction titles, notes or receipts.");
  }

  @GetMapping("/users/{id}/financial-trends")
  @PreAuthorize("hasAuthority('FINANCE_USER_SUMMARY_VIEW')")
  public List<Map<String, Object>> userTrends(@PathVariable UUID id, @RequestParam Map<String, String> q) {
    support.target(id);
    String c = currency(q);
    var r = support.range(q);
    audit.success("USER_FINANCIAL_SUMMARY_VIEWED", "FINANCE", id, null, null, Map.of("view", "trends"));
    return db.rows(
        """
        select date_trunc('month',transaction_date)::date as month,coalesce(sum(income),0) income,coalesce(sum(expense),0) expenses
        from financial_activity where user_id=:u and currency=:c and transaction_date between :f and :t group by 1 order by 1
        """,
        "u", id, "c", c, "f", r[0], "t", r[1]);
  }

  /** Guard against an empty status list producing invalid SQL. */
  static void nonEmpty(List<String> statuses) {
    if (statuses.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  }
}
