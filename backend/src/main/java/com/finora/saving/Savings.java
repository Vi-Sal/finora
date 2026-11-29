package com.finora.saving;

import static com.finora.common.Db.*;

import com.finora.common.Db;
import com.finora.notification.Notifications;
import com.finora.transaction.Ledger;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/saving-goals")
@Transactional
public class Savings {
  private final Db db;
  private final Ledger ledger;
  private final Notifications notices;

  public Savings(Db db, Ledger ledger, Notifications notices) {
    this.db = db;
    this.ledger = ledger;
    this.notices = notices;
  }

  public record Goal(
      @NotBlank @Size(max = 100) String name,
      @NotNull @Pattern(regexp = "USD|KHR", message = "Select USD or KHR") String currency,
      @NotNull @Positive BigDecimal target_amount,
      @NotNull LocalDate target_date,
      @PositiveOrZero BigDecimal planned_amount,
      @Pattern(regexp = "DAILY|WEEKLY|MONTHLY", message = "Select a contribution frequency")
          String frequency,
      @Pattern(
              regexp = "ACTIVE|COMPLETED|PAUSED|CANCELLED",
              message = "Select a supported goal status")
          String status,
      @Size(max = 1000) String description,
      String icon,
      Integer priority,
      UUID linked_wallet_id,
      String cover) {}

  public record Allocation(@NotNull UUID wallet_id, @NotNull @Positive BigDecimal amount) {}

  private static final String DETAILS =
      """
      select g.*,round(100*allocated/target_amount,2) progress, greatest(0,target_amount-allocated) remaining,
        greatest(0,target_date-(now() at time zone p.timezone)::date) days_remaining,
        round(greatest(0,target_amount-allocated)/greatest(1,ceil((target_date-(now() at time zone p.timezone)::date)/30.4375)),4) required_monthly,
        case when planned_amount>0 and ceil(greatest(0,target_amount-allocated)/nullif(planned_amount,0)) <= (case frequency when 'DAILY' then 36525 when 'WEEKLY' then 5218 else 1200 end) then ((now() at time zone p.timezone)::date + (ceil(greatest(0,target_amount-allocated)/planned_amount)::int *
          case frequency when 'WEEKLY' then interval '1 week' when 'DAILY' then interval '1 day' else interval '1 month' end))::date end estimated_date
        from goal_balances g join user_preferences p on p.user_id=g.user_id where g.user_id=:u
      """;

  private void checkLink(Goal g) {
    if (g.linked_wallet_id() != null)
      db.row(
          "select id from wallets where user_id=:u and id=:id and not archived and currency=:c",
          "u",
          db.user(),
          "id",
          g.linked_wallet_id(),
          "c",
          g.currency());
  }

  @GetMapping
  public List<Map<String, Object>> list() {
    return db.rows(DETAILS + " order by priority,target_date", "u", db.user());
  }

  @GetMapping("/{id}")
  public Map<String, Object> get(@PathVariable UUID id) {
    return db.row(DETAILS + " and g.id=:id", "u", db.user(), "id", id);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, UUID> create(@Valid @RequestBody Goal g) {
    checkLink(g);
    return Map.of(
        "id",
        db.insert(
            "insert into"
                + " saving_goals(user_id,name,currency,target_amount,target_date,planned_amount,frequency,description,icon,priority,linked_wallet_id,cover)"
                + " values(:u,:n,:c,:a,:d,:p,:f,:desc,:i,:pri,:w,:cover) returning id",
            "u",
            db.user(),
            "n",
            g.name(),
            "c",
            g.currency(),
            "a",
            money(g.target_amount(), true),
            "d",
            g.target_date(),
            "p",
            Objects.requireNonNullElse(g.planned_amount(), BigDecimal.ZERO),
            "f",
            Objects.toString(g.frequency(), "MONTHLY"),
            "desc",
            g.description(),
            "i",
            Objects.toString(g.icon(), "Target"),
            "pri",
            Objects.requireNonNullElse(g.priority(), 1),
            "w",
            g.linked_wallet_id(),
            "cover",
            g.cover()));
  }

  @PutMapping("/{id}")
  public Map<String, Object> edit(@PathVariable UUID id, @Valid @RequestBody Goal g) {
    checkLink(g);
    UUID u = db.user();
    db.lock(u);
    var goal = get(id);
    String status = Objects.toString(g.status(), goal.get("status").toString());
    BigDecimal allocated = (BigDecimal) goal.get("allocated");
    // Raising the target of a completed goal reopens it instead of rejecting the edit.
    if (status.equals("COMPLETED")
        && goal.get("status").equals("COMPLETED")
        && allocated.compareTo(g.target_amount()) < 0) status = "ACTIVE";
    require(goal.get("currency").equals(g.currency()), "Goal currency is fixed");
    require(
        !status.equals("CANCELLED") || allocated.signum() == 0,
        "Withdraw allocations before archiving");
    require(
        !status.equals("COMPLETED") || allocated.compareTo(g.target_amount()) >= 0,
        "The target has not yet been reached");
    db.run(
        "update saving_goals set"
            + " name=:n,target_amount=:a,target_date=:d,planned_amount=coalesce(:p,planned_amount),frequency=coalesce(:f,frequency),description=:desc,status=:s,priority=coalesce(:pri,priority),linked_wallet_id=:w,cover=:cover,updated_at=now()"
            + " where user_id=:u and id=:id",
        "u",
        u,
        "id",
        id,
        "n",
        g.name(),
        "a",
        money(g.target_amount(), true),
        "d",
        g.target_date(),
        "p",
        g.planned_amount(),
        "f",
        g.frequency(),
        "desc",
        g.description(),
        "s",
        status,
        "pri",
        g.priority(),
        "w",
        g.linked_wallet_id(),
        "cover",
        g.cover());
    return get(id);
  }

  @PostMapping("/{id}/contributions")
  public Map<String, Object> add(
      @PathVariable UUID id,
      @Valid @RequestBody Allocation a,
      @RequestHeader("Idempotency-Key") UUID key) {
    return allocate(id, a, key, false);
  }

  @PostMapping("/{id}/withdrawals")
  public Map<String, Object> release(
      @PathVariable UUID id,
      @Valid @RequestBody Allocation a,
      @RequestHeader("Idempotency-Key") UUID key) {
    return allocate(id, a, key, true);
  }

  private Map<String, Object> allocate(UUID id, Allocation a, UUID key, boolean withdraw) {
    UUID u = db.user();
    db.lock(u);
    var goal = get(id);
    String signature = "allocation:" + id + ":" + a + ":" + withdraw;
    var existing =
        db.rows(
            "select fingerprint from idempotency_records where user_id=:u and request_key=:k",
            "u",
            u,
            "k",
            key);
    if (!existing.isEmpty()) {
      require(existing.getFirst().get("fingerprint").equals(signature), "Request key already used");
      return goal;
    }
    var w =
        db.row(
            "select currency from wallets where user_id=:u and id=:id and not archived",
            "u",
            u,
            "id",
            a.wallet_id());
    require(w.get("currency").equals(goal.get("currency")), "Select a wallet in the goal currency");
    BigDecimal n = money(a.amount(), true);
    if (withdraw) {
      var reserved =
          (BigDecimal)
              db.row(
                      "select coalesce(sum(signed_amount),0) n from saving_contributions where"
                          + " user_id=:u and saving_goal_id=:id and wallet_id=:w",
                      "u",
                      u,
                      "id",
                      id,
                      "w",
                      a.wallet_id())
                  .get("n");
      require(reserved.compareTo(n) >= 0, "Withdrawal exceeds this wallet’s allocation");
      n = n.negate();
    } else require(goal.get("status").equals("ACTIVE"), "Only active goals accept contributions");
    var day = db.today(u);
    UUID movement =
        db.insert(
            "insert into"
                + " saving_contributions(user_id,saving_goal_id,wallet_id,signed_amount,contribution_date,historical_rate)"
                + " values(:u,:id,:w,:n,:d,:r) returning id",
            "u",
            u,
            "id",
            id,
            "w",
            a.wallet_id(),
            "n",
            n,
            "d",
            day,
            "r",
            db.rate(u, day));
    ledger.validateBalances(u);
    BigDecimal after = ((BigDecimal) goal.get("allocated")).add(n);
    if (after.compareTo((BigDecimal) goal.get("target_amount")) >= 0) {
      db.run(
          "update saving_goals set status='COMPLETED' where id=:id and user_id=:u",
          "id",
          id,
          "u",
          u);
      notices.send(
          u,
          "GOAL_COMPLETED",
          "Saving goal reached",
          goal.get("name") + " reached its target.",
          "/savings",
          id + ":complete");
    } else if (goal.get("status").equals("COMPLETED"))
      db.run(
          "update saving_goals set status='ACTIVE' where id=:id and user_id=:u", "id", id, "u", u);
    db.run(
        "insert into idempotency_records(user_id,request_key,fingerprint,resource_id)"
            + " values(:u,:k,:s,:id)",
        "u",
        u,
        "k",
        key,
        "s",
        signature,
        "id",
        movement);
    return get(id);
  }

  public record TransferAllocation(
      @NotNull UUID source_wallet_id,
      @NotNull UUID destination_wallet_id,
      @NotNull @Positive BigDecimal amount,
      BigDecimal agreed_rate,
      BigDecimal fee,
      @NotNull LocalDate transaction_date) {}

  @PostMapping("/{id}/fund-with-transfer")
  public Map<String, Object> transferAndAllocate(
      @PathVariable UUID id,
      @Valid @RequestBody TransferAllocation a,
      @RequestHeader("Idempotency-Key") UUID key) {
    UUID user = db.user();
    db.lock(user);
    get(id);
    var movement =
        new Ledger.Entry(
            "TRANSFER",
            "Saving goal transfer",
            a.amount(),
            a.source_wallet_id(),
            a.destination_wallet_id(),
            null,
            a.transaction_date(),
            null,
            a.agreed_rate(),
            a.fee(),
            null,
            null);
    UUID tx = ledger.post(user, movement, key);
    var posted =
        db.row(
            "select destination_amount from transactions where user_id=:u and id=:id and"
                + " status='POSTED'",
            "u",
            user,
            "id",
            tx);
    UUID allocationKey =
        UUID.nameUUIDFromBytes(
            ("reserve:" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    var goal =
        allocate(
            id,
            new Allocation(
                a.destination_wallet_id(), (BigDecimal) posted.get("destination_amount")),
            allocationKey,
            false);
    return Map.of("goal", goal, "transaction_id", tx);
  }

  @GetMapping("/{id}/history")
  public List<Map<String, Object>> history(@PathVariable UUID id) {
    get(id);
    return db.rows(
        "select c.*,w.name wallet_name from saving_contributions c join wallets w on"
            + " w.id=c.wallet_id where c.user_id=:u and c.saving_goal_id=:id order by c.created_at"
            + " desc",
        "u",
        db.user(),
        "id",
        id);
  }

  public record Scenario(
      @NotNull @Positive BigDecimal target,
      @NotNull @PositiveOrZero BigDecimal current,
      @NotNull @PositiveOrZero BigDecimal contribution,
      @NotNull LocalDate target_date,
      @DecimalMin("0") @DecimalMax("50") BigDecimal annual_interest,
      String frequency) {}

  @PostMapping("/simulate")
  public Map<String, Object> simulate(@Valid @RequestBody Scenario s) {
    return project(s, db.today(db.user()));
  }

  public static Map<String, Object> project(Scenario s, LocalDate today) {
    require(
        s.target_date().isAfter(today) && s.target_date().isBefore(today.plusYears(101)),
        "Choose a future date within 100 years");
    String freq = Objects.toString(s.frequency(), "MONTHLY");
    int perYear =
        switch (freq) {
          case "MONTHLY" -> 12;
          case "WEEKLY" -> 52;
          case "DAILY" -> 365;
          default -> throw new IllegalArgumentException();
        };
    BigDecimal interest =
        Objects.requireNonNullElse(s.annual_interest(), BigDecimal.ZERO)
            .divide(BigDecimal.valueOf(100L * perYear), 16, RoundingMode.HALF_EVEN);
    BigDecimal balance = s.current(), remaining = s.target().subtract(balance).max(BigDecimal.ZERO);
    List<Map<String, Object>> points = new ArrayList<>();
    LocalDate completion = remaining.signum() == 0 ? today : null;
    int periods = 0;
    BigDecimal factor = BigDecimal.ONE, annuity = BigDecimal.ZERO;
    for (int i = 1; ; i++) {
      LocalDate date =
          switch (freq) {
            case "MONTHLY" -> today.plusMonths(i);
            case "WEEKLY" -> today.plusWeeks(i);
            default -> today.plusDays(i);
          };
      if (date.isAfter(s.target_date())) break;
      periods++;
      factor = factor.multiply(BigDecimal.ONE.add(interest), MathContext.DECIMAL128);
      annuity =
          annuity
              .multiply(BigDecimal.ONE.add(interest), MathContext.DECIMAL128)
              .add(BigDecimal.ONE);
      balance =
          balance
              .multiply(BigDecimal.ONE.add(interest))
              .add(s.contribution())
              .setScale(8, RoundingMode.HALF_EVEN);
      if (completion == null && balance.compareTo(s.target()) >= 0) completion = date;
      if (points.isEmpty() || (i % Math.max(1, perYear / 4) == 0) || date.equals(s.target_date()))
        points.add(Map.of("date", date, "balance", balance));
    }
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("remaining", remaining);
    result.put("periods", periods);
    result.put("months_remaining", ChronoUnit.MONTHS.between(today, s.target_date()));
    result.put(
        "required",
        periods == 0
            ? null
            : s.target()
                .subtract(s.current().multiply(factor))
                .max(BigDecimal.ZERO)
                .divide(annuity, 4, RoundingMode.CEILING));
    result.put("projected", balance);
    result.put("completion", completion);
    result.put("points", points);
    result.put("assumed_returns", interest.signum() > 0);
    return result;
  }
}
