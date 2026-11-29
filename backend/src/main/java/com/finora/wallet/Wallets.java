package com.finora.wallet;

import static com.finora.common.Db.*;

import com.finora.common.Db;
import com.finora.transaction.Ledger;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/wallets")
@Transactional
public class Wallets {
  private final Db db;
  private final Ledger ledger;

  public Wallets(Db db, Ledger ledger) {
    this.db = db;
    this.ledger = ledger;
  }

  public record Wallet(
      @NotBlank @Size(max = 100) String name,
      @NotNull
          @Pattern(
              regexp = "CASH|BANK_ACCOUNT|SAVINGS_ACCOUNT|E_WALLET|INVESTMENT_ACCOUNT|OTHER",
              message = "Select a supported wallet type")
          String type,
      @Pattern(regexp = "USD|KHR") @NotNull String currency,
      @PositiveOrZero BigDecimal opening_balance,
      String icon,
      @Pattern(regexp = "#[a-fA-F0-9]{6}") String color,
      @Size(max = 1000) String description,
      Boolean liquid,
      Integer position) {}

  @GetMapping
  public List<Map<String, Object>> list() {
    return db.rows(
        "select * from wallet_balances where user_id=:u order by archived,position,created_at",
        "u",
        db.user());
  }

  @GetMapping("/{id}")
  public Map<String, Object> get(@PathVariable UUID id) {
    return db.row(
        "select * from wallet_balances where user_id=:u and id=:id", "u", db.user(), "id", id);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, Object> create(@Valid @RequestBody Wallet w) {
    UUID u = db.user();
    db.lock(u);
    var id =
        db.insert(
            "insert into wallets(user_id,name,type,currency,icon,color,description,liquid,position)"
                + " values(:u,:n,:t,:c,:i,:color,:d,:l,:p) returning id",
            "u",
            u,
            "n",
            w.name(),
            "t",
            w.type(),
            "c",
            w.currency(),
            "i",
            Objects.toString(w.icon(), "Wallet"),
            "color",
            Objects.toString(w.color(), "#2563eb"),
            "d",
            w.description(),
            "l",
            w.liquid() == null || w.liquid(),
            "p",
            Objects.requireNonNullElse(w.position(), 0));
    if (w.opening_balance() != null && w.opening_balance().signum() > 0)
      ledger.adjust(u, id, w.opening_balance(), "Opening balance", "OPENING");
    db.run(
        "update user_preferences set default_wallet=:id where user_id=:u and default_wallet is"
            + " null",
        "id",
        id,
        "u",
        u);
    return get(id);
  }

  @PutMapping("/{id}")
  public Map<String, Object> edit(@PathVariable UUID id, @Valid @RequestBody Wallet w) {
    var old = get(id);
    require(old.get("currency").equals(w.currency()), "Wallet currency is fixed");
    changed(
        db.run(
            "update wallets set"
                + " name=:n,type=:t,icon=coalesce(:i,icon),color=coalesce(:c,color),description=:d,liquid=coalesce(:l,liquid),position=coalesce(:p,position),updated_at=now()"
                + " where user_id=:u and id=:id",
            "u",
            db.user(),
            "id",
            id,
            "n",
            w.name(),
            "t",
            w.type(),
            "i",
            w.icon(),
            "c",
            w.color(),
            "d",
            w.description(),
            "l",
            w.liquid(),
            "p",
            w.position()));
    return get(id);
  }

  @PostMapping("/{id}/archive")
  public Map<String, Object> archive(@PathVariable UUID id) {
    UUID u = db.user();
    db.lock(u);
    var w = get(id);
    require(((BigDecimal) w.get("balance")).signum() == 0, "Move remaining funds before archiving");
    require(
        db.rows(
                "select id from recurring_transactions where user_id=:u and wallet_id=:id and not"
                    + " paused",
                "u",
                u,
                "id",
                id)
            .isEmpty(),
        "Pause linked recurring rules before archiving");
    db.run("update wallets set archived=true where user_id=:u and id=:id", "u", u, "id", id);
    db.run(
        "update user_preferences set default_wallet=null where user_id=:u and default_wallet=:id",
        "u",
        u,
        "id",
        id);
    return get(id);
  }

  public record Adjustment(@NotNull BigDecimal delta, @NotBlank String reason) {}

  @PostMapping("/{id}/adjustments")
  public Map<String, UUID> adjust(@PathVariable UUID id, @Valid @RequestBody Adjustment a) {
    return Map.of("id", ledger.adjust(db.user(), id, a.delta(), a.reason(), "ADJUSTMENT"));
  }

  public record Reconciliation(@NotNull BigDecimal actual_balance, @Size(max = 160) String note) {}

  /** Records the difference between the counted balance and the ledger balance. */
  @PostMapping("/{id}/reconcile")
  public Map<String, Object> reconcile(
      @PathVariable UUID id, @Valid @RequestBody Reconciliation r) {
    UUID u = db.user();
    db.lock(u);
    var w = get(id);
    require(!Boolean.TRUE.equals(w.get("archived")), "Archived wallets cannot be reconciled");
    BigDecimal actual = money(r.actual_balance(), false);
    require(actual.signum() >= 0, "Enter the balance you counted, zero or more");
    BigDecimal delta = actual.subtract((BigDecimal) w.get("balance"));
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("delta", delta);
    result.put("id", null);
    if (delta.signum() != 0) {
      String note = r.note() == null || r.note().isBlank() ? "Reconciliation" : r.note().strip();
      result.put("id", ledger.adjust(u, id, delta, note, "ADJUSTMENT"));
    }
    result.put("wallet", get(id));
    return result;
  }
}
