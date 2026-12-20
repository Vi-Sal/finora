package com.finora.transaction;

import com.finora.common.Db;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Transactional
public class Transactions {
  private final Db db;
  private final Ledger ledger;

  public Transactions(Db db, Ledger ledger) {
    this.db = db;
    this.ledger = ledger;
  }

  public static final String SELECT =
      """
      select t.*,w.name wallet_name,d.name destination_name,c.name category_name,c.color category_color,exists(select 1 from global_categories gc where gc.id=c.global_category_id and gc.created_by is null and gc.name=c.name) as builtin_category,
      coalesce((select sum(amount) from transactions f where f.parent_id=t.id and f.type='FEE' and f.status='POSTED'),0) fee,
      (select sign(e.signed_amount)::int from transaction_entries e where e.transaction_id=t.id and e.wallet_id=t.wallet_id order by e.created_at,e.id limit 1) direction,
      coalesce((select string_agg(g.name,', ' order by g.name) from tags g join transaction_tags x on x.tag_id=g.id where x.transaction_id=t.id),'') tag_names
      from transactions t join wallets w on t.wallet_id=w.id left join wallets d on d.id=t.destination_wallet_id left join categories c on c.id=t.category_id
      """;

  @GetMapping({"/transactions", "/wallets/{wallet}/transactions"})
  public Map<String, Object> list(
      @RequestParam Map<String, String> q, @PathVariable(required = false) UUID wallet) {
    return find(db.user(), q, wallet, false);
  }

  public Map<String, Object> find(UUID u, Map<String, String> q, UUID wallet, boolean export) {
    int page = Math.max(0, Integer.parseInt(q.getOrDefault("page", "0"))),
        size = Math.clamp(Integer.parseInt(q.getOrDefault("size", "25")), 1, 100);
    var p = db.args("u", u, "lim", size, "off", (long) page * size);
    StringBuilder where = new StringBuilder(" where t.user_id=:u");
    if (wallet != null || !q.getOrDefault("wallet", "").isBlank()) {
      where.append(" and (t.wallet_id=:wallet or t.destination_wallet_id=:wallet)");
      p.put("wallet", wallet != null ? wallet : UUID.fromString(q.get("wallet")));
    }
    for (String key :
        List.of(
            "category", "from", "to", "min", "max", "type", "currency", "status", "search",
            "source")) {
      var value = q.get(key);
      if (value == null || value.isBlank()) continue;
      String expr =
          switch (key) {
            case "category" -> "t.category_id=";
            case "from" -> "t.transaction_date>=";
            case "to" -> "t.transaction_date<=";
            case "min" -> "t.amount>=";
            case "max" -> "t.amount<=";
            case "search" ->
                "concat_ws(' ',t.title,t.description,c.name,(select string_agg(g.name,' ') from"
                    + " tags g join transaction_tags x on x.tag_id=g.id where"
                    + " x.transaction_id=t.id)) ilike ";
            default -> "t." + key + "=";
          };
      where.append(" and ").append(expr).append(":").append(key);
      p.put(
          key,
          switch (key) {
            case "category" -> UUID.fromString(value);
            case "from", "to" -> LocalDate.parse(value);
            case "min", "max" -> new BigDecimal(value);
            case "search" ->
                "%"
                    + value
                        .strip()
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_")
                    + "%";
            default -> value;
          });
    }
    String order =
        switch (q.getOrDefault("sort", "newest")) {
          case "oldest" -> "t.transaction_date asc";
          case "amount" -> "t.amount desc";
          default -> "t.transaction_date desc";
        };
    long total =
        db.jdbc
            .sql(
                "select count(*) from transactions t left join categories c on c.id=t.category_id"
                    + where)
            .params(p)
            .query(Long.class)
            .single();
    var items =
        db.jdbc
            .sql(
                SELECT
                    + where
                    + " order by "
                    + order
                    + ",t.created_at desc,t.id"
                    + (export ? "" : " limit :lim offset :off"))
            .params(p)
            .query()
            .listOfRows();
    return Map.of("items", items, "total", total, "page", page, "size", size);
  }

  @GetMapping("/transactions/{id}")
  public Map<String, Object> get(@PathVariable UUID id) {
    return db.row(SELECT + " where t.user_id=:u and t.id=:id", "u", db.user(), "id", id);
  }

  private void editable(Ledger.Entry e) {
    Db.require(
        Set.of("INCOME", "EXPENSE", "TRANSFER", "REFUND").contains(e.type()),
        "Choose income, expense, transfer or a linked refund");
  }

  @PostMapping("/transactions")
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, UUID> create(
      @Valid @RequestBody Ledger.Entry e, @RequestHeader("Idempotency-Key") UUID key) {
    editable(e);
    return Map.of("id", ledger.post(db.user(), e, key));
  }

  @PostMapping("/wallets/transfers")
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, UUID> transfer(
      @Valid @RequestBody Ledger.Entry e, @RequestHeader("Idempotency-Key") UUID key) {
    Db.require("TRANSFER".equals(e.type()), "A wallet transfer requires TRANSFER");
    return create(e, key);
  }

  @PutMapping("/transactions/{id}")
  public Map<String, UUID> edit(
      @PathVariable UUID id,
      @Valid @RequestBody Ledger.Entry e,
      @RequestHeader("Idempotency-Key") UUID key) {
    editable(e);
    return Map.of("id", ledger.update(db.user(), id, e, key));
  }

  @DeleteMapping("/transactions/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable UUID id) {
    ledger.delete(db.user(), id);
  }

  @PostMapping("/transactions/{id}/duplicate")
  public Map<String, UUID> duplicate(
      @PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key) {
    var t = get(id);
    UUID u = db.user();
    var e =
        new Ledger.Entry(
            (String) t.get("type"),
            (String) t.get("title"),
            (BigDecimal) t.get("amount"),
            (UUID) t.get("wallet_id"),
            (UUID) t.get("destination_wallet_id"),
            (UUID) t.get("category_id"),
            db.today(u),
            (String) t.get("description"),
            (BigDecimal) t.get("agreed_rate"),
            (BigDecimal) t.get("fee"),
            db
                .rows(
                    "select g.name from tags g join transaction_tags x on x.tag_id=g.id where"
                        + " x.transaction_id=:id and x.user_id=:u",
                    "id",
                    id,
                    "u",
                    u)
                .stream()
                .map(r -> r.get("name").toString())
                .toList(),
            (UUID) t.get("parent_id"));
    editable(e);
    return Map.of("id", ledger.post(u, e, key));
  }

  @GetMapping({"/transactions/export", "/analytics/export"})
  public ResponseEntity<String> export(@RequestParam Map<String, String> q) {
    var data = find(db.user(), q, null, true);
    var cols =
        List.of(
            "transaction_date",
            "title",
            "type",
            "amount",
            "currency",
            "wallet_name",
            "category_name",
            "status",
            "destination_name",
            "destination_amount",
            "destination_currency",
            "fee",
            "tag_names",
            "description",
            "source");
    var out = new StringBuilder(String.join(",", cols) + "\r\n");
    for (Object item : (List<?>) data.get("items")) {
      var r = (Map<?, ?>) item;
      out.append(String.join(",", cols.stream().map(k -> csv(r.get(k))).toList())).append("\r\n");
    }
    return ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=finora-transactions.csv")
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(out.toString());
  }

  static String csv(Object value) {
    String s = Objects.toString(value, "");
    if (s.stripLeading().matches("(?s)^[=+@-].*") || s.startsWith("\t") || s.startsWith("\r"))
      s = "'" + s;
    return "\"" + s.replace("\"", "\"\"") + "\"";
  }
}
