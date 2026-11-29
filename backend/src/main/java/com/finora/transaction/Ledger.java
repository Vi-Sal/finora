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
    UUID id = write(u, e, rule, null);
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

  private UUID write(UUID u, Entry e, UUID rule, UUID existing) {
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
                  + " user_id=:u and parent_id=:id and type='REFUND' and status='POSTED'"
                  + " and id<>coalesce(cast(:self as uuid),'00000000-0000-0000-0000-000000000000')",
              "self",
              existing,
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
        header(
            existing,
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

  /** Inserts a new header, or rewrites an existing one in place (same id, created_at kept). */
  private UUID header(
      UUID existing,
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
    if (existing == null)
      return insert(
          u, type, title, n, cur, wallet, category, day, note, target, dest, destId, agreed,
          historical, parent, rule);
    db.run(
        """
        update transactions set type=:t,title=:title,amount=:n,currency=:c,wallet_id=:w,category_id=:cat,
          transaction_date=:day,description=:note,destination_currency=:target,destination_amount=:dest,
          destination_wallet_id=:destId,agreed_rate=:agreed,historical_rate=:historical,parent_id=:parent,
          recurring_id=:rule,updated_at=now()
        where user_id=:u and id=:id
        """,
        "u", u, "id", existing, "t", type, "title", title, "n", n, "c", cur, "w", wallet, "cat",
        category, "day", day, "note", note, "target", target, "dest", dest, "destId", destId,
        "agreed", agreed, "historical", historical, "parent", parent, "rule", rule);
    return existing;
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
        insert into transactions(user_id,type,title,amount,currency,wallet_id,category_id,transaction_date,description,destination_currency,destination_amount,destination_wallet_id,agreed_rate,historical_rate,parent_id,recurring_id,source)
        values(:u,:t,:title,:n,:c,:w,:cat,:day,:note,:target,:dest,:destId,:agreed,:historical,:parent,:rule,:source) returning id
        """,
        "source",
        rule != null ? "RECURRING" : com.finora.common.Origin.current(),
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

  private static final Set<String> EDITABLE = Set.of("INCOME", "EXPENSE", "TRANSFER", "REFUND");

  /** JSON snapshot of a movement, its entries and linked fees, kept in the audit log. */
  private String snapshot(UUID u, UUID id) {
    return (String)
        db.row(
                """
                select json_build_object(
                  'transaction',(select row_to_json(t) from transactions t where t.id=:id and t.user_id=:u),
                  'entries',(select coalesce(json_agg(e),'[]') from transaction_entries e
                     where e.user_id=:u and e.transaction_id in (select id from transactions where user_id=:u and (id=:id or parent_id=:id) and type<>'REFUND')),
                  'fees',(select coalesce(json_agg(f),'[]') from transactions f where f.user_id=:u and f.parent_id=:id and f.type='FEE'),
                  'tags',(select coalesce(json_agg(g.name),'[]') from transaction_tags x join tags g on g.id=x.tag_id where x.transaction_id=:id)
                )::text s
                """,
                "u",
                u,
                "id",
                id)
            .get("s");
  }

  /** Removes the derived rows of a movement (entries, tags, linked fees) so it can be rewritten or deleted. */
  private void clearDerived(UUID u, List<UUID> ids) {
    var p = db.args("u", u, "ids", ids);
    db.jdbc
        .sql("delete from transaction_tags where user_id=:u and transaction_id in (:ids)")
        .params(p)
        .update();
    db.jdbc
        .sql("delete from transaction_entries where user_id=:u and transaction_id in (:ids)")
        .params(p)
        .update();
  }

  private List<UUID> fees(UUID u, UUID id) {
    return db
        .rows(
            "select id from transactions where user_id=:u and parent_id=:id and type='FEE'",
            "u",
            u,
            "id",
            id)
        .stream()
        .map(r -> (UUID) r.get("id"))
        .toList();
  }

  private void deleteRows(UUID u, List<UUID> ids) {
    if (ids.isEmpty()) return;
    clearDerived(u, ids);
    var p = db.args("u", u, "ids", ids);
    db.jdbc
        .sql("delete from transaction_attachments where user_id=:u and transaction_id in (:ids)")
        .params(p)
        .update();
    db.jdbc
        .sql("delete from idempotency_records where user_id=:u and resource_id in (:ids)")
        .params(p)
        .update();
    db.jdbc.sql("delete from transactions where user_id=:u and id in (:ids)").params(p).update();
  }

  /**
   * Edits a movement in place: same id and history position, recalculated ledger entries, fee and
   * rate snapshot. The previous version is kept only as an audit snapshot.
   */
  public UUID update(UUID u, UUID id, Entry e, UUID key) {
    db.lock(u);
    String signature =
        UUID.nameUUIDFromBytes(
                ("update:" + id + ":" + e).getBytes(java.nio.charset.StandardCharsets.UTF_8))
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
            HttpStatus.CONFLICT, "This request key was already used for a different change.");
      return id;
    }
    var old =
        db.row("select * from transactions where user_id=:u and id=:id", "u", u, "id", id);
    require(
        "POSTED".equals(old.get("status")),
        "This record was reversed by an earlier version of Finora. Delete it instead.");
    require(
        EDITABLE.contains(old.get("type")) && EDITABLE.contains(e.type()),
        "Correct opening balances and adjustments by reconciling the wallet.");
    var refunds =
        db.rows(
            "select amount,wallet_id from transactions where user_id=:u and parent_id=:id and"
                + " type='REFUND' and status='POSTED'",
            "u",
            u,
            "id",
            id);
    if (!refunds.isEmpty())
      require(
          e.type().equals(old.get("type")) && e.wallet_id().equals(old.get("wallet_id")),
          "This record has refunds. Delete them before changing its type or wallet.");
    String before = snapshot(u, id);
    var oldFees = fees(u, id);
    clearDerived(u, List.of(id));
    deleteRows(u, oldFees);
    write(u, e, (UUID) old.get("recurring_id"), id);
    if (!refunds.isEmpty()) {
      var refunded =
          refunds.stream()
              .map(r -> (BigDecimal) r.get("amount"))
              .reduce(BigDecimal.ZERO, BigDecimal::add);
      require(
          refunded.compareTo(e.amount()) <= 0,
          "Refunds already recorded exceed the new amount.");
    }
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
    db.audit(u, "TRANSACTION_EDITED", id, before);
    return id;
  }

  /**
   * Permanently deletes a movement with its entries, tags, receipts and linked transfer fees. A
   * recurring occurrence it settled becomes payable again (or skipped for auto-posting rules).
   */
  public void delete(UUID u, UUID id) {
    db.lock(u);
    var t = db.row("select * from transactions where user_id=:u and id=:id", "u", u, "id", id);
    require(!"FEE".equals(t.get("type")), "Delete the transfer this fee belongs to.");
    require(
        db.rows(
                "select id from transactions where user_id=:u and parent_id=:id and"
                    + " type='REFUND'",
                "u",
                u,
                "id",
                id)
            .isEmpty(),
        "Delete the refunds of this record first.");
    String before = snapshot(u, id);
    var ids = new ArrayList<UUID>(fees(u, id));
    ids.add(id);
    db.jdbc
        .sql(
            """
            update recurring_occurrences o set transaction_id=null,updated_at=now(),
              status=case when r.auto_post then 'SKIPPED' else 'PENDING' end
            from recurring_transactions r where r.id=o.rule_id and o.user_id=:u and o.transaction_id in (:ids)
            """)
        .params(db.args("u", u, "ids", ids))
        .update();
    deleteRows(u, ids);
    validateBalances(u);
    db.audit(u, "TRANSACTION_DELETED", id, before);
  }
}
