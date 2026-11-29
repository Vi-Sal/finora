package com.finora.currency;

import com.finora.common.Db;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/exchange-rates")
public class Rates {
  private final Db db;

  public Rates(Db db) {
    this.db = db;
  }

  public record Rate(
      @NotNull LocalDate effective_date,
      @NotNull @Positive @Digits(integer = 11, fraction = 8) BigDecimal khr_per_usd) {}

  @GetMapping
  public List<Map<String, Object>> list() {
    return db.rows(
        "select * from exchange_rates where user_id=:u order by effective_date desc",
        "u",
        db.user());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, UUID> add(@Valid @RequestBody Rate r) {
    return Map.of(
        "id",
        db.insert(
            "insert into exchange_rates(user_id,effective_date,khr_per_usd) values(:u,:d,:r) on"
                + " conflict(user_id,effective_date) do update set"
                + " khr_per_usd=excluded.khr_per_usd,updated_at=now() returning id",
            "u",
            db.user(),
            "d",
            r.effective_date(),
            "r",
            r.khr_per_usd()));
  }

  /** Removing a rate never changes posted transactions, which keep their own rate snapshot. */
  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@PathVariable UUID id) {
    Db.changed(
        db.run("delete from exchange_rates where user_id=:u and id=:id", "u", db.user(), "id", id));
  }
}
