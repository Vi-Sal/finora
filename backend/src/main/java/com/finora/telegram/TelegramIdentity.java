package com.finora.telegram;

import com.fasterxml.jackson.databind.JsonNode;
import com.finora.common.Db;
import com.finora.security.AuthPolicy;
import com.finora.security.Otp;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Telegram as Finora's identity channel: registration and migration deep links
 * ({@code /start reg_…}, {@code /start mig_…}), the explicit confirmation, optional phone sharing,
 * one-time code delivery and security notifications.
 *
 * <p>Identity always comes from the verified bot update (numeric user id and private chat id),
 * never from the browser. Codes are sent directly and synchronously to the private chat and are
 * never written to the outbox, the database or logs.
 */
@Component
public class TelegramIdentity {
  private static final Logger log = LoggerFactory.getLogger(TelegramIdentity.class);
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z", Locale.ENGLISH);

  private final Db db;
  private final TelegramApi api;
  private final TelegramOutbox out;
  private final TelegramText text;
  private final TelegramProperties props;
  private final AuthPolicy policy;
  private final Otp otp;
  private final TransactionTemplate tx;

  public TelegramIdentity(
      Db db, TelegramApi api, TelegramOutbox out, TelegramText text, TelegramProperties props,
      AuthPolicy policy, Otp otp, TransactionTemplate tx) {
    this.db = db;
    this.api = api;
    this.out = out;
    this.text = text;
    this.props = props;
    this.policy = policy;
    this.otp = otp;
    this.tx = tx;
  }

  public static String hashToken(AuthPolicy policy, String token) {
    return policy.digest("registration", token);
  }

  // ------------------------------------------------------------------ routing from TelegramBot

  /**
   * Handles registration/migration updates for any sender (linked or not). Returns true when the
   * update was an identity update and must not reach the financial bot.
   */
  public boolean handle(JsonNode update, JsonNode message, JsonNode from, long chat, String lang, String input, String callbackId) {
    if (callbackId != null) {
      String data = update.path("callback_query").path("data").asText("");
      if (!data.startsWith("ra:")) return false;
      out.answer(callbackId, null);
      String[] p = data.split(":");
      if (p.length == 3) tx.executeWithoutResult(s -> decide(p[2], p[1].equals("y"), from, chat, lang));
      return true;
    }
    if (input != null && (input.startsWith("/start reg_") || input.startsWith("/start mig_"))) {
      String token = input.substring("/start reg_".length()).strip();
      tx.executeWithoutResult(s -> start(token, from, chat, lang));
      return true;
    }
    if (message.has("contact")) {
      tx.executeWithoutResult(s -> contact(message.path("contact"), from, chat, lang));
      return true;
    }
    if (input != null && (input.equals(text.t("en", "auth.phone.skip")) || input.equals(text.t("km", "auth.phone.skip")))) {
      boolean handled = Boolean.TRUE.equals(tx.execute(s -> skip(from.path("id").asLong(), chat, lang)));
      return handled;
    }
    return false;
  }

  // ------------------------------------------------------------------ /start reg_TOKEN

  void start(String token, JsonNode from, long chat, String lang) {
    long tgUser = from.path("id").asLong();
    if (!token.matches("[A-Za-z0-9_-]{20,64}")) {
      out.message(null, chat, text.t(lang, "auth.link.invalid"), null);
      return;
    }
    var rows = db.rows(
        """
        select id,kind,user_id,code,status,full_name,username,normalized_username,token_consumed_at,
          token_expires_at>now() token_live, expires_at>now() live
        from auth_registrations where token_hash=:h for update
        """,
        "h", hashToken(policy, token));
    if (rows.isEmpty()) {
      out.message(null, chat, text.t(lang, "auth.link.invalid"), null);
      return;
    }
    var r = rows.getFirst();
    UUID id = (UUID) r.get("id");
    if (r.get("token_consumed_at") != null || !"TELEGRAM_PENDING".equals(r.get("status"))
        || !Boolean.TRUE.equals(r.get("token_live")) || !Boolean.TRUE.equals(r.get("live"))) {
      out.message(null, chat, text.t(lang, "auth.link.invalid"), null);
      return;
    }
    // The Finora username is the user's own choice; identity is the numeric Telegram user id.
    // A Telegram username is optional and stored for display only.
    String tgUsername = from.path("username").asText("");
    var linked = db.rows("select user_id from telegram_accounts where telegram_user_id=:t and status<>'DISCONNECTED'", "t", tgUser);
    boolean sameUser = !linked.isEmpty() && Objects.equals(linked.getFirst().get("user_id"), r.get("user_id"));
    if (!linked.isEmpty() && !sameUser) {
      problem(id, "TELEGRAM_ALREADY_REGISTERED");
      out.message(null, chat, text.t(lang, "auth.already"), null);
      return;
    }
    // The token is single-use from here on; the identity waits for an explicit confirmation.
    db.run(
        """
        update auth_registrations set token_consumed_at=now(),problem=null,telegram_user_id=:t,telegram_chat_id=:c,
          telegram_username=:un,telegram_first_name=:fn,telegram_last_name=:ln,telegram_language_code=:lc,
          updated_at=now(),version=version+1 where id=:id
        """,
        "t", tgUser, "c", chat, "un", tgUsername.isBlank() ? null : trim(tgUsername, 64), "fn", trim(from.path("first_name").asText(null), 128),
        "ln", trim(from.path("last_name").asText(null), 128), "lc", trim(from.path("language_code").asText(null), 16), "id", id);
    String key = "MIGRATION".equals(r.get("kind")) ? "auth.mig.confirm" : "auth.reg.confirm";
    var kb = TelegramApi.keyboard(
        List.of(TelegramApi.button(text.t(lang, "auth.btn.yes"), "ra:y:" + r.get("code")),
            TelegramApi.button(text.t(lang, "auth.btn.no"), "ra:n:" + r.get("code"))));
    out.message(null, chat, text.t(lang, key, r.get("full_name"), r.get("username")), kb);
    out.flushAfterCommit();
  }

  private void problem(UUID registration, String code) {
    db.run("update auth_registrations set problem=:p,updated_at=now() where id=:id", "p", code, "id", registration);
  }

  // ------------------------------------------------------------------ confirm / cancel

  void decide(String code, boolean yes, JsonNode from, long chat, String lang) {
    long tgUser = from.path("id").asLong();
    var rows = db.rows(
        "select id,kind,status,full_name,telegram_user_id,telegram_chat_id,expires_at>now() live from auth_registrations where code=:c for update",
        "c", code);
    if (rows.isEmpty()) return;
    var r = rows.getFirst();
    // Only the Telegram account that opened the link, in its own private chat, may answer.
    if (r.get("telegram_user_id") == null || ((Number) r.get("telegram_user_id")).longValue() != tgUser
        || ((Number) r.get("telegram_chat_id")).longValue() != chat) return;
    if (!"TELEGRAM_PENDING".equals(r.get("status")) || !Boolean.TRUE.equals(r.get("live"))) {
      out.message(null, chat, text.t(lang, "auth.link.invalid"), null);
      out.flushAfterCommit();
      return;
    }
    UUID id = (UUID) r.get("id");
    if (!yes) {
      db.run("update auth_registrations set status='CANCELLED',updated_at=now() where id=:id", "id", id);
      out.message(null, chat, text.t(lang, "auth.cancelled"), null);
      out.flushAfterCommit();
      return;
    }
    db.run("update auth_registrations set status='TELEGRAM_CONNECTED',problem=null,updated_at=now(),version=version+1 where id=:id", "id", id);
    out.message(null, chat, text.t(lang, "auth.connected"), null);
    if (policy.phoneCollection) {
      db.run("update auth_registrations set phone_status='REQUESTED' where id=:id and phone_status='NONE'", "id", id);
      out.message(null, chat, text.t(lang, "auth.phone.ask"), contactKeyboard(lang));
    }
    out.flushAfterCommit();
    // The code goes out right away; phone sharing never blocks it.
    sendRegistrationCode(id, lang);
  }

  /** Issues and delivers the registration/migration code. Returns false when delivery failed. */
  public boolean sendRegistrationCode(UUID registration, String lang) {
    var r = db.row("select kind,full_name,telegram_chat_id from auth_registrations where id=:id", "id", registration);
    var purpose = "MIGRATION".equals(r.get("kind")) ? Otp.Purpose.ACCOUNT_MIGRATION : Otp.Purpose.REGISTRATION;
    var issued = otp.issue(purpose, Otp.Subject.registration(registration), null);
    boolean sent = deliverCode(((Number) r.get("telegram_chat_id")).longValue(), lang, (String) r.get("full_name"), issued.code(), false);
    db.run(
        "update auth_registrations set status=case when status in ('TELEGRAM_CONNECTED','OTP_PENDING') then :s else status end,"
            + "problem=:p,updated_at=now() where id=:id",
        "s", sent ? "OTP_PENDING" : "TELEGRAM_CONNECTED", "p", sent ? null : "OTP_DELIVERY_FAILED", "id", registration);
    return sent;
  }

  /** Sends a code to a verified private chat, with a native copy button. Never logs the code. */
  public boolean deliverCode(long chat, String lang, String name, String code, boolean reset) {
    var body = new LinkedHashMap<String, Object>();
    body.put("chat_id", chat);
    body.put("text", text.t(lang, reset ? "auth.otp.reset" : "auth.otp", name, code));
    body.put("parse_mode", "HTML");
    body.put("protect_content", true);
    body.put("reply_markup", Map.of("inline_keyboard",
        List.of(List.of(Map.of("text", text.t(lang, "auth.otp.copy"), "copy_text", Map.of("text", code))))));
    try {
      api.call("sendMessage", body);
      return true;
    } catch (RuntimeException e) {
      log.warn("Verification code delivery failed: {}", e.getClass().getSimpleName());
      return false;
    }
  }

  private Map<String, Object> contactKeyboard(String lang) {
    var share = new LinkedHashMap<String, Object>();
    share.put("text", text.t(lang, "auth.phone.share"));
    share.put("request_contact", true);
    return Map.of(
        "keyboard", List.of(List.of(share), List.of(Map.of("text", text.t(lang, "auth.phone.skip")))),
        "resize_keyboard", true,
        "one_time_keyboard", true);
  }

  private static Map<String, Object> removeKeyboard() {
    return Map.of("remove_keyboard", true);
  }

  // ------------------------------------------------------------------ phone number

  void contact(JsonNode contact, JsonNode from, long chat, String lang) {
    long tgUser = from.path("id").asLong();
    var rows = db.rows(
        """
        select id,user_id,status from auth_registrations where telegram_user_id=:t and telegram_chat_id=:c
          and phone_status='REQUESTED' and status not in ('EXPIRED','CANCELLED')
        order by created_at desc limit 1 for update
        """,
        "t", tgUser, "c", chat);
    if (rows.isEmpty()) {
      linkedContact(contact, tgUser, chat, lang);
      return;
    }
    var r = rows.getFirst();
    UUID id = (UUID) r.get("id");
    // Only the sender's own contact counts: forwarded or other people's contacts are refused.
    if (contact.path("user_id").asLong(0) != tgUser) {
      out.message(null, chat, text.t(lang, "auth.phone.notyours"), contactKeyboard(lang));
      out.flushAfterCommit();
      return;
    }
    String e164 = e164(contact.path("phone_number").asText(""));
    if (e164 == null) {
      db.run("update auth_registrations set phone_status='SKIPPED',updated_at=now() where id=:id", "id", id);
      out.message(null, chat, text.t(lang, "auth.phone.invalid"), removeKeyboard());
      out.flushAfterCommit();
      return;
    }
    db.run(
        "update auth_registrations set phone_status='SHARED',phone_number=:n,phone_number_shared_at=now(),updated_at=now() where id=:id",
        "n", e164, "id", id);
    // Registration already finished: the number goes straight to the profile.
    if ("COMPLETED".equals(r.get("status")) && r.get("user_id") != null)
      db.run(
          "update users set phone_number=:n,phone_number_source='TELEGRAM_CONTACT',phone_number_shared_at=now(),updated_at=now() where id=:u",
          "n", e164, "u", r.get("user_id"));
    out.message(null, chat, text.t(lang, "auth.phone.saved"), removeKeyboard());
    out.flushAfterCommit();
  }

  /** A linked user shares their own number at any time (via /phone); others' contacts are refused. */
  private void linkedContact(JsonNode contact, long tgUser, long chat, String lang) {
    var linked = db.rows(
        "select user_id from telegram_accounts where telegram_user_id=:t and telegram_chat_id=:c and status='CONNECTED'",
        "t", tgUser, "c", chat);
    if (linked.isEmpty()) return; // unknown senders' contacts are ignored, never stored
    if (contact.path("user_id").asLong(0) != tgUser) {
      out.message(null, chat, text.t(lang, "auth.phone.notyours"), contactKeyboard(lang));
      out.flushAfterCommit();
      return;
    }
    String e164 = e164(contact.path("phone_number").asText(""));
    if (e164 == null) {
      out.message(null, chat, text.t(lang, "auth.phone.invalid"), removeKeyboard());
      out.flushAfterCommit();
      return;
    }
    UUID user = (UUID) linked.getFirst().get("user_id");
    db.run(
        "update users set phone_number=:n,phone_number_source='TELEGRAM_CONTACT',phone_number_shared_at=now(),updated_at=now() where id=:u",
        "n", e164, "u", user);
    db.audit(user, "PHONE_NUMBER_SHARED", user);
    out.message(null, chat, text.t(lang, "auth.phone.saved"), removeKeyboard());
    out.flushAfterCommit();
  }

  /** /phone: offers Telegram's share-contact button to a linked user. */
  public void askPhone(long chat, String lang) {
    out.message(null, chat, text.t(lang, "auth.phone.ask.linked"), contactKeyboard(lang));
    out.flushAfterCommit();
  }

  /**
   * Keeps the stored Telegram profile (username, names, language) current from every update of a
   * linked user; each change is audited with the before and after values. Display only: the
   * identity stays the numeric Telegram user id.
   */
  public void refreshProfile(UUID account, UUID user, JsonNode from) {
    String un = trim(blankToNull(from.path("username").asText(null)), 64);
    String fn = trim(blankToNull(from.path("first_name").asText(null)), 128);
    String ln = trim(blankToNull(from.path("last_name").asText(null)), 128);
    String lc = trim(blankToNull(from.path("language_code").asText(null)), 16);
    var before = db.rows(
        """
        select telegram_username,first_name,last_name,language_code from telegram_accounts where id=:id
          and (telegram_username is distinct from :un or first_name is distinct from :fn
            or last_name is distinct from :ln or language_code is distinct from :lc)
        """,
        "id", account, "un", un, "fn", fn, "ln", ln, "lc", lc);
    if (before.isEmpty()) return;
    db.run(
        "update telegram_accounts set telegram_username=:un,first_name=:fn,last_name=:ln,language_code=:lc,updated_at=now() where id=:id",
        "un", un, "fn", fn, "ln", ln, "lc", lc, "id", account);
    try {
      var b = before.getFirst();
      var details = new LinkedHashMap<String, Object>();
      details.put("before", Map.of("username", Objects.toString(b.get("telegram_username"), ""), "first_name", Objects.toString(b.get("first_name"), ""),
          "last_name", Objects.toString(b.get("last_name"), ""), "language_code", Objects.toString(b.get("language_code"), "")));
      details.put("after", Map.of("username", Objects.toString(un, ""), "first_name", Objects.toString(fn, ""),
          "last_name", Objects.toString(ln, ""), "language_code", Objects.toString(lc, "")));
      db.audit(user, "TELEGRAM_PROFILE_UPDATED", account, new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(details));
    } catch (Exception e) {
      db.audit(user, "TELEGRAM_PROFILE_UPDATED", account);
    }
  }

  private static String blankToNull(String v) {
    return v == null || v.isBlank() ? null : v;
  }

  boolean skip(long tgUser, long chat, String lang) {
    int n = db.run(
        "update auth_registrations set phone_status='SKIPPED',updated_at=now() where telegram_user_id=:t and phone_status='REQUESTED'",
        "t", tgUser);
    if (n == 0)
      n = db.rows("select 1 from telegram_accounts where telegram_user_id=:t and status='CONNECTED'", "t", tgUser).size();
    if (n == 0) return false;
    out.message(null, chat, text.t(lang, "auth.phone.skipped"), removeKeyboard());
    out.flushAfterCommit();
    return true;
  }

  /** E.164 for a valid Cambodian or international number, else null. */
  public static String e164(String raw) {
    if (raw == null || raw.isBlank()) return null;
    String s = raw.strip();
    if (!s.startsWith("+") && s.matches("\\d{8,15}") && !s.startsWith("0")) s = "+" + s; // Telegram omits the +
    var util = PhoneNumberUtil.getInstance();
    try {
      var n = util.parse(s, "KH");
      return util.isValidNumber(n) ? util.format(n, PhoneNumberUtil.PhoneNumberFormat.E164) : null;
    } catch (NumberParseException e) {
      return null;
    }
  }

  // ------------------------------------------------------------------ notifications (no secrets)

  private Optional<Map<String, Object>> chatOf(UUID user) {
    var linked = db.rows(
            """
            select a.id,a.telegram_chat_id,coalesce(p.language,'en') language,coalesce(up.timezone,'Asia/Phnom_Penh') tz
            from telegram_accounts a left join telegram_preferences p on p.telegram_account_id=a.id
            left join user_preferences up on up.user_id=a.user_id
            where a.user_id=:u and a.status='CONNECTED'
            """,
            "u", user)
        .stream()
        .findFirst();
    if (linked.isPresent()) return linked;
    // Administrator without its own Telegram link: codes and notices go to the configured chat.
    return db.rows(
            """
            select null::uuid id,u.admin_telegram_chat_id telegram_chat_id,coalesce(up.language,'en') language,
              coalesce(up.timezone,'Asia/Phnom_Penh') tz
            from users u join user_roles ur on ur.user_id=u.id and ur.role_id=2
            left join user_preferences up on up.user_id=u.id
            where u.id=:u and u.admin_telegram_chat_id is not null
            """,
            "u", user)
        .stream()
        .findFirst();
  }

  /** Queues a security or welcome notice to the user's own private chat (never the alert channel). */
  public void notify(UUID user, String key, Object... args) {
    chatOf(user)
        .ifPresent(
            a -> {
              String lang = (String) a.get("language");
              String time = ZonedDateTime.now(ZoneId.of((String) a.get("tz"))).format(TIME);
              Object[] all = new Object[args.length + 1];
              all[0] = time;
              System.arraycopy(args, 0, all, 1, args.length);
              out.message((UUID) a.get("id"), ((Number) a.get("telegram_chat_id")).longValue(), text.t(lang, key, all), null);
              out.flushInBackground();
            });
  }

  /**
   * Sends a notice right away (not via the outbox) and reports whether Telegram accepted it, for
   * flows that record delivery (administrator-initiated password reset). No secrets in the text.
   */
  public boolean notifyNow(UUID user, String key, Map<String, Object> keyboard, Object... args) {
    var a = chatOf(user);
    if (a.isEmpty()) return false;
    String lang = (String) a.get().get("language");
    String time = ZonedDateTime.now(ZoneId.of((String) a.get().get("tz"))).format(TIME);
    Object[] all = new Object[args.length + 1];
    all[0] = time;
    System.arraycopy(args, 0, all, 1, args.length);
    var body = new LinkedHashMap<String, Object>();
    body.put("chat_id", ((Number) a.get().get("telegram_chat_id")).longValue());
    body.put("text", text.t(lang, key, all));
    body.put("parse_mode", "HTML");
    if (keyboard != null) body.put("reply_markup", keyboard);
    try {
      api.call("sendMessage", body);
      return true;
    } catch (RuntimeException e) {
      log.warn("Telegram notice delivery failed: {}", e.getClass().getSimpleName());
      return false;
    }
  }

  public String baseUrl() {
    return props.baseUrl;
  }

  /** Personal-finance bot features: ACTIVE accounts with the USER role only. */
  public boolean financeAllowed(UUID user) {
    return !db.rows(
            "select 1 from users u join user_roles ur on ur.user_id=u.id where u.id=:u and u.status='ACTIVE' and ur.role_id=1",
            "u", user)
        .isEmpty();
  }

  /** Telegram chat id of a user's verified link, if any. */
  public Optional<Long> verifiedChat(UUID user) {
    return chatOf(user).map(a -> ((Number) a.get("telegram_chat_id")).longValue());
  }

  public String language(UUID user) {
    return chatOf(user).map(a -> (String) a.get("language")).orElse("en");
  }

  private static String trim(String v, int max) {
    return v == null ? null : v.length() > max ? v.substring(0, max) : v;
  }

  /** For the deep link shown on the web. */
  public String botUsername() {
    return props.username;
  }
}
