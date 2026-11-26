package com.finora.transaction;

import static com.finora.common.Db.*;

import com.finora.common.Db;
import jakarta.validation.constraints.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class Ledger {
  public record Entry(
      @NotBlank String type,
      @NotBlank @Size(max = 160) String title,
      @NotNull BigDecimal amount,
      @NotNull UUID wallet_id,
      UUID destination_wallet_id,
      UUID category_id,
      @NotNull LocalDate transaction_date,
      @Size(max = 4000) String description,
      BigDecimal agreed_rate,
      BigDecimal fee,
      List<String> tags,
      UUID parent_id) {}

  private final Db db;

  public Ledger(Db db) {
    this.db = db;
  }

  public UUID post(UUID u, Entry e, UUID key) {
    return post(u, e, key, null);
  }

  public UUID post(UUID u, Entry e, UUID key, UUID rule) {
    return post(u, e, key, rule, "post:" + rule);
  }

  private UUID post(UUID u, Entry e, UUID key, UUID rule, String operation) {
    db.lock(u);
    String signature =
        java.util
            .UUID
            .nameUUIDFromBytes(
                (operation + ":" + e).getBytes(java.nio.charset.StandardCharsets.UTF_8))
            .toString();
    var existing =
        db.rows(
            "select fingerprint,resource_id from idempotency_records where user_id=:u and"
                + " request_key=:k",
            "u",
            u,
            "k",
            key);
    if (!existing.isEmpty()) {
      if (!existing.getFirst().get("fingerprint").equals(signature))
        throw new ResponseStatusException(
            HttpStatus.CONFLICT, "This request key was already used for a different transaction.");
      return (UUID) existing.getFirst().get("resource_id");
    }
    UUID id = write(u, e, rule);
    validateBalances(u);
    db.run(
        "insert into idempotency_records(user_id,request_key,fingerprint,resource_id)"
            + " values(:u,:k,:f,:id)",
        "u",
        u,
        "k",
        key,
        "f",
        signature,
        "id",
        id);
    db.audit(u, "TRANSACTION_POSTED", id);
    return id;
  }

  private UUID write(UUID u, Entry e, UUID rule) {
    var w = wallet(u, e.wallet_id());
    String cur = (String) w.get("currency");
    require(
        e.transaction_date() != null && !e.transaction_date().isAfter(db.today(u)),
        "Posted movements must be dated today or earlier");
    var n = money(e.amount(), true);
    String type = e.type();
    UUID cat = e.category_id();
    int sign = 1;
    BigDecimal dest = null, rate = null, historical = db.rate(u, e.transaction_date());
    String target = null;
    require(
        Set.of("INCOME", "EXPENSE", "TRANSFER", "OPENING", "ADJUSTMENT", "REFUND").contains(type),
        "Unsupported movement");
    if (type.equals("REFUND")) {
      var original =
          db.row(
              "select * from transactions where user_id=:u and id=:id and status='POSTED' and type"
                  + " in ('INCOME','EXPENSE')",
              "u",
              u,
              "id",
              e.parent_id());
      require(original.get("wallet_id").equals(e.wallet_id()), "Refund must use original wallet");
      require(
          !e.transaction_date()
              .isBefore(((java.sql.Date) original.get("transaction_date")).toLocalDate()),
          "Refund predates the original");
      var remaining =
          db.row(
              "select :a::numeric-coalesce(sum(amount),0) remaining from transactions where"
                  + " user_id=:u and parent_id=:id and type='REFUND' and status='POSTED'",
              "a",
              original.get("amount"),
              "u",
              u,
              "id",
              e.parent_id());
      require(
          n.compareTo((BigDecimal) remaining.get("remaining")) <= 0,
          "Refund exceeds the unrefunded amount");
      cat = (UUID) original.get("category_id");
      sign = original.get("type").equals("INCOME") ? -1 : 1;
    } else {
      require(e.parent_id() == null, "Only refunds can select a parent transaction");
      if (type.equals("INCOME") || type.equals("EXPENSE")) {
        db.row(
            "select id from categories where user_id=:u and id=:id and type=:t and not archived",
            "u",
            u,
            "id",
            cat,
            "t",
            type);
        sign = type.equals("INCOME") ? 1 : -1;
      } else require(cat == null, "Select a category for income or expense only");
    }
    if (type.equals("TRANSFER")) {
      require(
          !e.wallet_id().equals(e.destination_wallet_id()),
          "Choose a different destination wallet");
      target = (String) wallet(u, e.destination_wallet_id()).get("currency");
      sign = -1;
      if (target.equals(cur)) {
        rate = BigDecimal.ONE;
        dest = n;
      } else {
        rate = e.agreed_rate();
        require(
            rate != null && rate.signum() > 0 && rate.stripTrailingZeros().scale() <= 8,
            "Enter the agreed destination units per source unit");
        dest = money(n.multiply(rate).setScale(4, RoundingMode.HALF_EVEN), true);
        historical =
            cur.equals("USD") ? rate : BigDecimal.ONE.divide(rate, 8, RoundingMode.HALF_EVEN);
      }
    } else
      require(
          e.destination_wallet_id() == null && (e.fee() == null || e.fee().signum() == 0),
          "Only transfers have a destination or fee");
    UUID id =
        insert(
            u,
            type,
            e.title(),
            n,
            cur,
            e.wallet_id(),
            cat,
            e.transaction_date(),
            e.description(),
            target,
            dest,
            e.destination_wallet_id(),
            rate,
            historical,
            e.parent_id(),
            rule);
    move(u, id, e.wallet_id(), n.multiply(BigDecimal.valueOf(sign)));
    if (dest != null) {
      move(u, id, e.destination_wallet_id(), dest);
      if (e.fee() != null && e.fee().signum() != 0) {
        var fee = money(e.fee(), true);
        UUID f =
            insert(
                u,
                "FEE",
                "Transfer fee",
                fee,
                cur,
                e.wallet_id(),
                null,
                e.transaction_date(),
                null,
                null,
                null,
                null,
                null,
                historical,
                id,
                null);
        move(u, f, e.wallet_id(), fee.negate());
      }
    }
    if (e.tags() != null) {
      require(e.tags().size() <= 20, "Use up to 20 tags");
      for (String tag : new HashSet<>(e.tags())) {
        require(
            tag != null && !tag.isBlank() && tag.length() <= 64, "Enter a tag of 1–64 characters");
        var tid =
            db.insert(
                "insert into tags(user_id,name) values(:u,:n) on conflict(user_id,name) do update"
                    + " set name=excluded.name returning id",
                "u",
                u,
                "n",
                tag.strip());
        db.run(
            "insert into transaction_tags(user_id,transaction_id,tag_id) values(:u,:id,:tag) on"
                + " conflict do nothing",
            "u",
            u,
            "id",
            id,
            "tag",
            tid);
      }
    }
    return id;
  }

  private Map<String, Object> wallet(UUID u, UUID id) {
    return db.row(
        "select * from wallets where user_id=:u and id=:id and not archived", "u", u, "id", id);
  }

  private UUID insert(
      UUID u,
      String type,
      String title,
      BigDecimal n,
      String cur,
      UUID wallet,
      UUID category,
      LocalDate day,
      String note,
      String target,
      BigDecimal dest,
      UUID destId,
      BigDecimal agreed,
      BigDecimal historical,
      UUID parent,
      UUID rule) {
    return db.insert(
        """
        insert into transactions(user_id,type,title,amount,currency,wallet_id,category_id,transaction_date,description,destination_currency,destination_amount,destination_wallet_id,agreed_rate,historical_rate,parent_id,recurring_id)
        values(:u,:t,:title,:n,:c,:w,:cat,:day,:note,:target,:dest,:destId,:agreed,:historical,:parent,:rule) returning id
        """,
        "u",
        u,
        "t",
        type,
        "title",
        title,
        "n",
        n,
        "c",
        cur,
        "w",
        wallet,
        "cat",
        category,
        "day",
        day,
        "note",
        note,
        "target",
        target,
        "dest",
        dest,
        "destId",
        destId,
        "agreed",
        agreed,
        "historical",
        historical,
        "parent",
        parent,
        "rule",
        rule);
  }

  private void move(UUID u, UUID id, UUID wallet, BigDecimal n) {
    db.run(
        "insert into transaction_entries(user_id,transaction_id,wallet_id,signed_amount)"
            + " values(:u,:id,:w,:n)",
        "u",
        u,
        "id",
        id,
        "w",
        wallet,
        "n",
        n);
  }

  public void validateBalances(UUID u) {
    require(
        db.rows(
                "select id from wallet_balances where user_id=:u and balance<reserved limit 1",
                "u",
                u)
            .isEmpty(),
        "Insufficient available funds. Release savings or fund the wallet first.");
  }

  public UUID adjust(UUID u, UUID wallet, BigDecimal delta, String reason, String type) {
    db.lock(u);
    money(delta, false);
    require(
        delta.signum() != 0 && reason != null && !reason.isBlank(),
        "Enter a nonzero movement and a reason");
    var w = wallet(u, wallet);
    var day = db.today(u);
    var id =
        insert(
            u,
            type,
            reason,
            delta.abs(),
            (String) w.get("currency"),
            wallet,
            null,
            day,
            null,
            null,
            null,
            null,
            null,
            db.rate(u, day),
            null,
            null);
    move(u, id, wallet, delta);
    validateBalances(u);
    db.audit(u, type, id);
    return id;
  }

  public void reverse(UUID u, UUID id, boolean check) {
    db.lock(u);
    var row =
        db.row(
            "select type,status from transactions where user_id=:u and id=:id", "u", u, "id", id);
    require(
        row.get("status").equals("POSTED")
            && !Set.of("OPENING", "ADJUSTMENT", "FEE").contains(row.get("type")),
        "Use a balance adjustment or the parent movement for this record");
    require(
        db.rows(
                "select id from transactions where user_id=:u and parent_id=:id and type='REFUND'"
                    + " and status='POSTED'",
                "u",
                u,
                "id",
                id)
            .isEmpty(),
        "Reverse linked refunds first");
    for (var tx :
        db.rows(
            "select id from transactions where user_id=:u and status='POSTED' and (id=:id or"
                + " (parent_id=:id and type='FEE'))",
            "u",
            u,
            "id",
            id)) {
      db.run(
          """
          insert into transaction_entries(user_id,transaction_id,wallet_id,signed_amount)
          select user_id,transaction_id,wallet_id,-signed_amount from transaction_entries where transaction_id=:id and user_id=:u
          """,
          "u",
          u,
          "id",
          tx.get("id"));
      db.run(
          "update transactions set status='REVERSED',updated_at=now() where id=:id and user_id=:u",
          "id",
          tx.get("id"),
          "u",
          u);
    }
    if (check) {
      validateBalances(u);
      db.run(
          "update recurring_occurrences set status='SKIPPED',updated_at=now() where user_id=:u and"
              + " transaction_id=:id",
          "u",
          u,
          "id",
          id);
    }
    db.audit(u, "REVERSED", id);
  }

  public UUID replace(UUID u, UUID id, Entry e, UUID key) {
    db.lock(u);
    var previous =
        db.row(
            "select recurring_id from transactions where user_id=:u and id=:id", "u", u, "id", id);
    UUID rule = (UUID) previous.get("recurring_id");
    String operation = "replace:" + id;
    var existing =
        db.rows(
            "select resource_id from idempotency_records where user_id=:u and request_key=:k",
            "u",
            u,
            "k",
            key);
    if (!existing.isEmpty()) return post(u, e, key, rule, operation);
    reverse(u, id, false);
    UUID replacement = post(u, e, key, rule, operation);
    db.run(
        "update transaction_attachments set transaction_id=:new where user_id=:u and"
            + " transaction_id=:old",
        "new",
        replacement,
        "old",
        id,
        "u",
        u);
    db.run(
        "update recurring_occurrences set transaction_id=:new where user_id=:u and"
            + " transaction_id=:old",
        "new",
        replacement,
        "old",
        id,
        "u",
        u);
    db.audit(u, "REPLACED_" + id, replacement);
    return replacement;
  }
}
