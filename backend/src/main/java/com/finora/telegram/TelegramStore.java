package com.finora.telegram;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.finora.common.Db;
import java.security.SecureRandom;
import java.util.*;
import org.springframework.stereotype.Service;

/** Persistence for linked Telegram accounts, permissions, preferences, conversations and drafts. */
@Service
public class TelegramStore {
  /** Integration permissions; high-risk mutations default to off and are enforced here. */
  public enum Permission {
    RECORD_TRANSACTIONS(true),
    VIEW_SUMMARIES(true),
    VIEW_BALANCES(true),
    VIEW_HISTORY(true),
    VIEW_GOALS(true),
    VIEW_BUDGETS(true),
    RECEIVE_NOTIFICATIONS(true),
    RECEIVE_REPORTS(false),
    TRANSFERS(false),
    DELETE_TRANSACTIONS(false),
    MANAGE_SAVINGS(false),
    MANAGE_RECURRING(false),
    MINI_APP(false),
    RECEIPT_OCR(false),
    VOICE(false),
    AI_ASSISTANT(false);

    public final boolean byDefault;

    Permission(boolean byDefault) {
      this.byDefault = byDefault;
    }
  }

  public record Account(
      UUID id,
      UUID userId,
      long telegramUserId,
      long chatId,
      String status,
      String language,
      boolean privacy,
      UUID expenseWallet,
      UUID incomeWallet) {
    public boolean km() {
      return "km".equals(language);
    }
  }

  public record Pending(
      UUID id,
      UUID accountId,
      UUID userId,
      String code,
      String type,
      ObjectNode data,
      String status,
      int version,
      UUID idempotencyKey,
      UUID result,
      boolean expired) {}

  private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
  private final Db db;
  private final ObjectMapper json;
  private final TelegramProperties props;
  private final SecureRandom random = new SecureRandom();

  public TelegramStore(Db db, ObjectMapper json, TelegramProperties props) {
    this.db = db;
    this.json = json;
    this.props = props;
  }

  private static final String ACCOUNT =
      """
      select a.id,a.user_id,a.telegram_user_id,a.telegram_chat_id,a.status,p.language,p.privacy_mode,
        p.default_expense_wallet_id,p.default_income_wallet_id
      from telegram_accounts a join telegram_preferences p on p.telegram_account_id=a.id
      join users u on u.id=a.user_id
      """;

  private Account map(Map<String, Object> r) {
    return new Account(
        (UUID) r.get("id"),
        (UUID) r.get("user_id"),
        ((Number) r.get("telegram_user_id")).longValue(),
        ((Number) r.get("telegram_chat_id")).longValue(),
        (String) r.get("status"),
        (String) r.get("language"),
        Boolean.TRUE.equals(r.get("privacy_mode")),
        (UUID) r.get("default_expense_wallet_id"),
        (UUID) r.get("default_income_wallet_id"));
  }

  /** The live link for a Telegram user whose Finora account is active. */
  public Optional<Account> byTelegramUser(long telegramUserId) {
    return db
        .rows(
            ACCOUNT
                + " where a.telegram_user_id=:t and a.status='CONNECTED' and u.status='ACTIVE'",
            "t",
            telegramUserId)
        .stream()
        .findFirst()
        .map(this::map);
  }

  public Optional<Account> byUser(UUID user) {
    return db.rows(ACCOUNT + " where a.user_id=:u and a.status='CONNECTED'", "u", user).stream()
        .findFirst()
        .map(this::map);
  }

  public void touch(UUID account) {
    db.run(
        "update telegram_accounts set last_active_at=now() where id=:id and (last_active_at is null"
            + " or last_active_at<now()-interval '1 minute')",
        "id",
        account);
  }

  // ------------------------------------------------------------------ permissions

  public boolean allowed(UUID account, Permission p) {
    var rows =
        db.rows(
            "select enabled from telegram_permissions where telegram_account_id=:a and"
                + " permission=:p",
            "a",
            account,
            "p",
            p.name());
    return rows.isEmpty() ? p.byDefault : Boolean.TRUE.equals(rows.getFirst().get("enabled"));
  }

  public Map<String, Boolean> permissions(UUID account) {
    Map<String, Boolean> out = new LinkedHashMap<>();
    for (var p : Permission.values()) out.put(p.name(), p.byDefault);
    for (var r :
        db.rows(
            "select permission,enabled from telegram_permissions where telegram_account_id=:a",
            "a",
            account))
      if (out.containsKey((String) r.get("permission")))
        out.put((String) r.get("permission"), (Boolean) r.get("enabled"));
    return out;
  }

  public void setPermission(UUID account, Permission p, boolean enabled) {
    db.run(
        """
        insert into telegram_permissions(telegram_account_id,permission,enabled) values(:a,:p,:e)
        on conflict(telegram_account_id,permission) do update set enabled=excluded.enabled,updated_at=now()
        """,
        "a",
        account,
        "p",
        p.name(),
        "e",
        enabled);
  }

  // ------------------------------------------------------------------ conversations

  public void startConversation(UUID account, String type, String step, ObjectNode state) {
    db.run(
        """
        insert into telegram_conversations(telegram_account_id,conversation_type,current_step,state_data,expires_at)
        values(:a,:t,:s,cast(:d as jsonb),now()+make_interval(mins=>:m))
        on conflict(telegram_account_id) do update set conversation_type=excluded.conversation_type,
          current_step=excluded.current_step,state_data=excluded.state_data,expires_at=excluded.expires_at,
          version=telegram_conversations.version+1,updated_at=now()
        """,
        "a",
        account,
        "t",
        type,
        "s",
        step,
        "d",
        state.toString(),
        "m",
        props.conversationMinutes);
  }

  /** The active, unexpired conversation, if any. */
  public Optional<Map<String, Object>> conversation(UUID account) {
    return db
        .rows(
            "select conversation_type,current_step,state_data::text state from"
                + " telegram_conversations where telegram_account_id=:a and expires_at>now()",
            "a",
            account)
        .stream()
        .findFirst();
  }

  public ObjectNode state(Map<String, Object> conversation) {
    try {
      return (ObjectNode) json.readTree((String) conversation.get("state"));
    } catch (Exception e) {
      return json.createObjectNode();
    }
  }

  public void endConversation(UUID account) {
    db.run("delete from telegram_conversations where telegram_account_id=:a", "a", account);
  }

  // ------------------------------------------------------------------ pending actions

  /** Creates a single-use draft; any older open draft of the account is cancelled. */
  public Pending createPending(Account a, String type, ObjectNode data) {
    db.run(
        "update telegram_pending_actions set status='CANCELLED',cancelled_at=now(),updated_at=now()"
            + " where telegram_account_id=:a and status='PENDING'",
        "a",
        a.id());
    String code = code();
    db.run(
        """
        insert into telegram_pending_actions(telegram_account_id,user_id,code,action_type,action_data,expires_at)
        values(:a,:u,:c,:t,cast(:d as jsonb),now()+make_interval(mins=>:m))
        """,
        "a",
        a.id(),
        "u",
        a.userId(),
        "c",
        code,
        "t",
        type,
        "d",
        data.toString(),
        "m",
        props.actionMinutes);
    return pending(a.id(), code, false).orElseThrow();
  }

  /** Loads a draft owned by the account; {@code lock} takes a row lock for confirmation. */
  public Optional<Pending> pending(UUID account, String code, boolean lock) {
    return db
        .rows(
            "select id,telegram_account_id,user_id,code,action_type,action_data::text"
                + " data,status,version,idempotency_key,resulting_entity_id,expires_at<now() expired"
                + " from telegram_pending_actions where telegram_account_id=:a and code=:c"
                + (lock ? " for update" : ""),
            "a",
            account,
            "c",
            code)
        .stream()
        .findFirst()
        .map(
            r -> {
              ObjectNode data;
              try {
                data = (ObjectNode) json.readTree((String) r.get("data"));
              } catch (Exception e) {
                data = json.createObjectNode();
              }
              return new Pending(
                  (UUID) r.get("id"),
                  (UUID) r.get("telegram_account_id"),
                  (UUID) r.get("user_id"),
                  (String) r.get("code"),
                  (String) r.get("action_type"),
                  data,
                  (String) r.get("status"),
                  ((Number) r.get("version")).intValue(),
                  (UUID) r.get("idempotency_key"),
                  (UUID) r.get("resulting_entity_id"),
                  Boolean.TRUE.equals(r.get("expired")));
            });
  }

  /** Saves edited draft data and bumps its version so older confirmation buttons stop working. */
  public int updatePending(Pending p, ObjectNode data) {
    db.run(
        "update telegram_pending_actions set action_data=cast(:d as jsonb),version=version+1,"
            + "expires_at=now()+make_interval(mins=>:m),updated_at=now() where id=:id and"
            + " status='PENDING'",
        "d",
        data.toString(),
        "m",
        props.actionMinutes,
        "id",
        p.id());
    return p.version() + 1;
  }

  public void finishPending(UUID id, String status, UUID result) {
    db.run(
        "update telegram_pending_actions set status=:s,resulting_entity_id=:r,updated_at=now(),"
            + " confirmed_at=case when :s='COMPLETED' then now() else confirmed_at end,"
            + " completed_at=case when :s='COMPLETED' then now() else completed_at end,"
            + " cancelled_at=case when :s='CANCELLED' then now() else cancelled_at end"
            + " where id=:id",
        "s",
        status,
        "r",
        result,
        "id",
        id);
  }

  public void cancelAll(UUID account) {
    db.run(
        "update telegram_pending_actions set status='CANCELLED',cancelled_at=now(),updated_at=now()"
            + " where telegram_account_id=:a and status='PENDING'",
        "a",
        account);
    endConversation(account);
  }

  private String code() {
    var sb = new StringBuilder(10);
    for (int i = 0; i < 10; i++) sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
    return sb.toString();
  }

  public ObjectNode node() {
    return json.createObjectNode();
  }
}
