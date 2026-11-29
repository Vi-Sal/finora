package com.finora.telegram;

import static com.finora.common.Db.require;

import com.fasterxml.jackson.databind.JsonNode;
import com.finora.common.Db;
import com.finora.telegram.TelegramStore.Permission;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Finora Web side of the integration: secure account linking, unlinking, preferences, permissions
 * and activity. Every endpoint requires the signed-in Finora session.
 *
 * <p>Linking: the web creates a single-use token (only its SHA-256 hash is stored, 5-minute
 * lifetime) shown as a deep link. Telegram presents it with /start, which records the Telegram
 * user and chat as pending. The signed-in web session must then approve within the approval
 * window; only then is the link created, atomically, and the token is consumed.
 */
@RestController
@RequestMapping("/api/v1/integrations/telegram")
public class TelegramLinks {
  private final Db db;
  private final TelegramProperties props;
  private final TelegramStore store;
  private final TelegramOutbox out;
  private final TelegramText text;
  private final SecureRandom random = new SecureRandom();

  public TelegramLinks(
      Db db, TelegramProperties props, TelegramStore store, @Lazy TelegramOutbox out, TelegramText text) {
    this.db = db;
    this.props = props;
    this.store = store;
    this.out = out;
    this.text = text;
  }

  static String hash(String token) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private void configured() {
    if (!props.ready())
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, props.problem());
  }

  // ------------------------------------------------------------------ status

  @GetMapping({"/status", "/link/status"})
  public Map<String, Object> status() {
    UUID u = db.user();
    db.run(
        "update telegram_link_tokens set status='EXPIRED' where user_id=:u and ((status='ISSUED' and expires_at<now())"
            + " or (status='PENDING' and approval_expires_at<now()))",
        "u",
        u);
    var result = new LinkedHashMap<String, Object>();
    result.put("configured", props.ready());
    result.put("problem", props.problem());
    result.put("bot_username", props.username);
    result.put("bot_url", "https://t.me/" + props.username);
    var account =
        db.rows(
            "select telegram_username,first_name,status,linked_at,last_active_at,disconnected_at from telegram_accounts"
                + " where user_id=:u order by linked_at desc limit 1",
            "u",
            u);
    var token =
        db.rows(
            "select status,expires_at,approval_expires_at,pending_username,pending_first_name,created_at from"
                + " telegram_link_tokens where user_id=:u order by created_at desc limit 1",
            "u",
            u);
    String status = "NOT_CONNECTED";
    if (!account.isEmpty()) {
      var a = account.getFirst();
      status = a.get("status").equals("DISCONNECTED") ? "DISCONNECTED" : (String) a.get("status");
      result.put("account", a);
    }
    if (!status.equals("CONNECTED") && !status.equals("BLOCKED") && !token.isEmpty()) {
      var t = token.getFirst();
      switch ((String) t.get("status")) {
        case "ISSUED" -> {
          status = "WAITING";
          result.put("link", t);
        }
        case "PENDING" -> {
          status = "PENDING";
          result.put("link", t);
        }
        case "EXPIRED" -> {
          if (status.equals("NOT_CONNECTED")) status = "EXPIRED";
        }
        default -> {}
      }
    }
    result.put("status", status);
    return result;
  }

  // ------------------------------------------------------------------ linking

  @PostMapping("/link")
  @Transactional
  public Map<String, Object> link() {
    // Finora 1.7: Telegram is linked and verified during registration or account migration only.
    // Re-linking another Telegram account (TELEGRAM_RELINK) is not available yet.
    if (true)
      throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
          "Telegram is connected when you create or upgrade your account.");
    configured();
    UUID u = db.user();
    db.lock(u);
    require(store.byUser(u).isEmpty(), "Telegram is already connected. Disconnect it first.");
    db.run(
        "update telegram_link_tokens set status='CANCELLED' where user_id=:u and status in ('ISSUED','PENDING')",
        "u",
        u);
    byte[] bytes = new byte[24];
    random.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    var row =
        db.row(
            "insert into telegram_link_tokens(user_id,token_hash,expires_at) values(:u,:h,now()+make_interval(mins=>:m))"
                + " returning expires_at",
            "u",
            u,
            "h",
            hash(token),
            "m",
            props.linkTokenMinutes);
    db.audit(u, "TELEGRAM_LINK_STARTED", null);
    return Map.of(
        "deep_link", "https://t.me/" + props.username + "?start=link_" + token,
        "expires_at", row.get("expires_at"));
  }

  /** Called from the bot when an unlinked user opens a deep link. */
  @Transactional
  public void startFromTelegram(String token, JsonNode from, long chat, String lang) {
    long tgUser = from.path("id").asLong();
    if (!token.matches("[A-Za-z0-9_-]{20,64}")) {
      out.message(null, chat, text.t(lang, "link.used"), null);
      return;
    }
    var rows =
        db.rows(
            "select id,user_id,status,pending_telegram_user_id from telegram_link_tokens where token_hash=:h for update",
            "h",
            hash(token));
    if (rows.isEmpty()) {
      out.message(null, chat, text.t(lang, "link.used"), null);
      return;
    }
    var t = rows.getFirst();
    boolean issued =
        t.get("status").equals("ISSUED")
            && !db.rows("select 1 from telegram_link_tokens where id=:id and expires_at>now()", "id", t.get("id")).isEmpty();
    boolean samePending =
        t.get("status").equals("PENDING") && Objects.equals(((Number) Objects.requireNonNullElse(t.get("pending_telegram_user_id"), 0)).longValue(), tgUser);
    if (!issued && !samePending) {
      out.message(null, chat, text.t(lang, "link.used"), null);
      return;
    }
    if (!db.rows("select 1 from telegram_accounts where telegram_user_id=:t and status<>'DISCONNECTED'", "t", tgUser).isEmpty()) {
      out.message(null, chat, text.t(lang, "link.taken"), null);
      return;
    }
    db.run(
        """
        update telegram_link_tokens set status='PENDING',pending_telegram_user_id=:t,pending_telegram_chat_id=:c,
          pending_username=:un,pending_first_name=:fn,approval_expires_at=now()+make_interval(mins=>:m) where id=:id
        """,
        "t", tgUser, "c", chat, "un", trim(from.path("username").asText(null), 64), "fn", trim(from.path("first_name").asText(null), 128),
        "m", props.approvalMinutes, "id", t.get("id"));
    out.message(
        null,
        chat,
        text.t(lang, "link.pending", props.approvalMinutes),
        TelegramApi.keyboard(List.of(TelegramApi.link(text.t(lang, "btn.web"), props.baseUrl + "/settings?connect=telegram"))));
  }

  private static String trim(String s, int max) {
    return s == null ? null : s.length() > max ? s.substring(0, max) : s;
  }

  /** The signed-in Finora user approves the pending Telegram account. */
  @PostMapping("/link/approve")
  @Transactional
  public Map<String, Object> approve() {
    configured();
    UUID u = db.user();
    db.lock(u);
    var rows =
        db.rows(
            "select * from telegram_link_tokens where user_id=:u and status='PENDING' and approval_expires_at>now()"
                + " order by created_at desc limit 1 for update",
            "u",
            u);
    if (rows.isEmpty())
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "There is no pending Telegram connection to approve.");
    require(store.byUser(u).isEmpty(), "Telegram is already connected. Disconnect it first.");
    var t = rows.getFirst();
    long tgUser = ((Number) t.get("pending_telegram_user_id")).longValue();
    long chat = ((Number) t.get("pending_telegram_chat_id")).longValue();
    require(
        db.rows("select 1 from telegram_accounts where telegram_user_id=:t and status<>'DISCONNECTED'", "t", tgUser).isEmpty(),
        "This Telegram account is connected to another Finora account.");
    UUID account =
        db.insert(
            "insert into telegram_accounts(user_id,telegram_user_id,telegram_chat_id,telegram_username,first_name)"
                + " values(:u,:t,:c,:un,:fn) returning id",
            "u", u, "t", tgUser, "c", chat, "un", t.get("pending_username"), "fn", t.get("pending_first_name"));
    db.run("insert into telegram_preferences(telegram_account_id) values(:a)", "a", account);
    db.run(
        "update telegram_link_tokens set status='APPROVED',consumed_at=now() where id=:id",
        "id",
        t.get("id"));
    db.audit(u, "TELEGRAM_LINKED", account);
    var a = store.byUser(u).orElseThrow();
    out.message(
        account,
        chat,
        text.t(a.language(), "link.approved") + "\n\n" + text.t(a.language(), "privacy.note"),
        TelegramApi.keyboard(List.of(TelegramApi.button(text.t(a.language(), "btn.home"), "m:home"))));
    out.flushAfterCommit();
    return status();
  }

  @PostMapping("/link/reject")
  @Transactional
  public Map<String, Object> reject() {
    UUID u = db.user();
    var rows =
        db.rows(
            "update telegram_link_tokens set status='REJECTED',consumed_at=now() where user_id=:u and status in ('ISSUED','PENDING')"
                + " returning pending_telegram_chat_id",
            "u",
            u);
    for (var r : rows)
      if (r.get("pending_telegram_chat_id") != null)
        out.message(null, ((Number) r.get("pending_telegram_chat_id")).longValue(), text.t("en", "link.rejected"), null);
    out.flushAfterCommit();
    return status();
  }

  @DeleteMapping("/link")
  @Transactional
  public Map<String, Object> unlink() {
    if (true)
      throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
          "Telegram is your sign-in recovery channel and can't be disconnected.");
    disconnect(db.user(), "WEB");
    return status();
  }

  /** Ends the link and revokes everything bound to it: drafts, conversations, queued messages. */
  @Transactional
  public void disconnect(UUID user, String by) {
    var account = store.byUser(user).or(() -> db.rows(
            "select id from telegram_accounts where user_id=:u and status='BLOCKED'", "u", user).stream()
        .findFirst()
        .map(r -> new TelegramStore.Account((UUID) r.get("id"), user, 0, 0, "BLOCKED", "en", false, null, null)));
    if (account.isEmpty()) return;
    UUID id = account.get().id();
    store.cancelAll(id);
    db.run(
        "update telegram_outbox set delivery_status='CANCELLED',updated_at=now() where telegram_account_id=:a and delivery_status='PENDING'",
        "a",
        id);
    db.run(
        "update telegram_accounts set status='DISCONNECTED',disconnected_at=now(),updated_at=now(),version=version+1 where id=:a",
        "a",
        id);
    db.audit(user, "TELEGRAM_UNLINKED_" + by, id);
  }

  // ------------------------------------------------------------------ preferences & permissions

  private UUID accountId() {
    return store
        .byUser(db.user())
        .map(TelegramStore.Account::id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Telegram is not connected."));
  }

  @GetMapping("/preferences")
  public Map<String, Object> preferences() {
    return db.row(
        "select language,default_expense_wallet_id,default_income_wallet_id,privacy_mode,daily_summary_enabled,"
            + "to_char(daily_summary_time,'HH24:MI') daily_summary_time,weekly_summary_enabled,weekly_summary_day,"
            + "to_char(weekly_summary_time,'HH24:MI') weekly_summary_time,monthly_summary_enabled,budget_alerts,bill_reminders,"
            + "saving_reminders,to_char(quiet_start,'HH24:MI') quiet_start,to_char(quiet_end,'HH24:MI') quiet_end"
            + " from telegram_preferences where telegram_account_id=:a",
        "a",
        accountId());
  }

  private static final Set<String> BOOLEAN_PREFS =
      Set.of("privacy_mode", "daily_summary_enabled", "weekly_summary_enabled", "monthly_summary_enabled", "budget_alerts", "bill_reminders", "saving_reminders");

  @PatchMapping("/preferences")
  @Transactional
  public Map<String, Object> updatePreferences(@RequestBody Map<String, Object> patch) {
    UUID a = accountId();
    UUID u = db.user();
    for (var e : patch.entrySet()) {
      String k = e.getKey();
      Object v = e.getValue();
      Object value;
      String cast = "";
      if (BOOLEAN_PREFS.contains(k)) {
        require(v instanceof Boolean, "Select true or false");
        value = v;
      } else
        switch (k) {
          case "language" -> {
            require("en".equals(v) || "km".equals(v), "Choose English or Khmer");
            value = v;
          }
          case "weekly_summary_day" -> {
            int d = Integer.parseInt(String.valueOf(v));
            require(d >= 1 && d <= 7, "Choose a weekday");
            value = d;
          }
          case "daily_summary_time", "weekly_summary_time", "quiet_start", "quiet_end" -> {
            require(v == null || String.valueOf(v).matches("([01]\\d|2[0-3]):[0-5]\\d"), "Use HH:MM");
            require(v != null || k.startsWith("quiet"), "Enter a time");
            value = v;
            cast = "::time";
          }
          case "default_expense_wallet_id", "default_income_wallet_id" -> {
            if (v == null) value = null;
            else {
              UUID w = UUID.fromString(v.toString());
              db.row("select id from wallets where user_id=:u and id=:w and not archived", "u", u, "w", w);
              value = w;
            }
          }
          default -> throw new IllegalArgumentException();
        }
      // k is one of the allow-listed column names above.
      String expr = cast.isEmpty() ? ":v" : "cast(cast(:v as text) as time)";
      db.run(
          "update telegram_preferences set " + k + "=" + expr + ",updated_at=now() where telegram_account_id=:a",
          "v",
          value,
          "a",
          a);
    }
    return preferences();
  }

  @GetMapping("/permissions")
  public Map<String, Boolean> permissions() {
    return store.permissions(accountId());
  }

  @PatchMapping("/permissions")
  @Transactional
  public Map<String, Boolean> updatePermissions(@RequestBody Map<String, Boolean> patch) {
    UUID a = accountId();
    for (var e : patch.entrySet()) {
      Permission p;
      try {
        p = Permission.valueOf(e.getKey());
      } catch (IllegalArgumentException ex) {
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Unknown permission");
      }
      require(e.getValue() != null, "Select on or off");
      if (List.of(Permission.MINI_APP, Permission.RECEIPT_OCR, Permission.VOICE, Permission.AI_ASSISTANT).contains(p))
        require(!e.getValue(), "This feature is not available yet.");
      store.setPermission(a, p, e.getValue());
    }
    db.audit(db.user(), "TELEGRAM_PERMISSIONS_CHANGED", a);
    return store.permissions(a);
  }

  // ------------------------------------------------------------------ activity & test

  @GetMapping("/activity")
  public Map<String, Object> activity() {
    UUID u = db.user();
    var result = new LinkedHashMap<String, Object>();
    result.put(
        "transactions_30d",
        db.row("select count(*) n from transactions where user_id=:u and source='TELEGRAM' and created_at>now()-interval '30 days'", "u", u).get("n"));
    result.put(
        "recent",
        db.rows(
            "select id,title,amount,currency,type,transaction_date,created_at from transactions where user_id=:u and source='TELEGRAM'"
                + " order by created_at desc limit 5",
            "u",
            u));
    store.byUser(u).ifPresent(a -> result.put(
        "failed_messages_7d",
        db.row("select count(*) n from telegram_outbox where telegram_account_id=:a and delivery_status='FAILED' and created_at>now()-interval '7 days'", "a", a.id()).get("n")));
    return result;
  }

  @PostMapping("/test-notification")
  public Map<String, Object> test() {
    configured();
    var a = store.byUser(db.user()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Telegram is not connected."));
    out.message(a.id(), a.chatId(), text.t(a.language(), "test.notification"), null);
    out.flushAfterCommit();
    return Map.of("queued", true);
  }
}
