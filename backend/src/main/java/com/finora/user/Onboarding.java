package com.finora.user;

import com.finora.budget.Budgets;
import com.finora.common.Db;
import com.finora.saving.Savings;
import com.finora.wallet.Wallets;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/onboarding")
public class Onboarding {
  private final Db db;
  private final Wallets wallets;
  private final Savings savings;
  private final Budgets budgets;

  public Onboarding(Db db, Wallets wallets, Savings savings, Budgets budgets) {
    this.db = db;
    this.wallets = wallets;
    this.savings = savings;
    this.budgets = budgets;
  }

  public record Setup(
      @Pattern(regexp = "USD|KHR", message = "Select USD or KHR") String currency,
      @Valid @NotNull Wallets.Wallet wallet,
      @Valid Savings.Goal goal,
      @Valid Budgets.Budget budget) {}

  @PostMapping
  @Transactional
  public Map<String, Object> complete(@Valid @RequestBody Setup s) {
    UUID u = db.user();
    db.lock(u);
    var prefs = db.row("select onboarded from user_preferences where user_id=:u", "u", u);
    if (Boolean.TRUE.equals(prefs.get("onboarded"))) return prefs;
    Db.require(s.goal() == null || s.budget() == null, "Select one optional plan");
    if (db.rows("select id from wallets where user_id=:u and not archived limit 1", "u", u)
        .isEmpty()) wallets.create(s.wallet());
    if (s.goal() != null) savings.create(s.goal());
    if (s.budget() != null) budgets.create(s.budget());
    db.run(
        "update user_preferences set onboarded=true,currency=:c where user_id=:u",
        "u",
        u,
        "c",
        s.currency() != null ? s.currency() : s.wallet().currency());
    return Map.of("onboarded", true);
  }
}
