package com.finora.telegram;

import com.finora.common.Db;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Owner alerts posted by Finora Bot to an admin group or channel (TELEGRAM_ADMIN_CHAT_ID) when an
 * account is created or someone signs in. Queued in the same transaction as the event through the
 * durable outbox and delivered after commit, so a rolled-back registration never alerts and a
 * Telegram outage never blocks sign-in. Disabled when the chat id is not configured.
 */
@Service
public class AdminAlerts {
  private static final Logger log = LoggerFactory.getLogger(AdminAlerts.class);
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ENGLISH);

  private final Db db;
  private final TelegramOutbox outbox;
  private final TelegramProperties props;
  private final Long chatId;
  private final ZoneId zone;

  public AdminAlerts(
      Db db,
      TelegramOutbox outbox,
      TelegramProperties props,
      @Value("${TELEGRAM_ADMIN_CHAT_ID:}") String chatId,
      @Value("${TELEGRAM_ADMIN_TIMEZONE:Asia/Phnom_Penh}") String zone) {
    this.db = db;
    this.outbox = outbox;
    this.props = props;
    Long parsed = null;
    try {
      if (!chatId.isBlank()) parsed = Long.parseLong(chatId.strip());
    } catch (NumberFormatException e) {
      log.warn("TELEGRAM_ADMIN_CHAT_ID is not a number; admin alerts are disabled");
    }
    this.chatId = parsed;
    this.zone = ZoneId.of(zone);
  }

  /** The bot stays silent in the admin chat: it only posts alerts there. */
  public boolean isAdminChat(long chat) {
    return chatId != null && chatId == chat;
  }

  /** The admin chat id, or null when alerts are off. */
  public Long chatId() {
    return chatId;
  }

  public boolean enabled() {
    return chatId != null && props.ready();
  }

  public void accountCreated(UUID user, String method) {
    send(user, "🆕 <b>New Finora account</b>", method, "Created");
  }

  public void signedIn(UUID user, String method) {
    send(user, "🔑 <b>Finora sign-in</b>", method, "Login time");
  }

  private void send(UUID user, String title, String method, String timeLabel) {
    if (!enabled()) return;
    try {
      var rows = db.rows("select username,email,full_name from users where id=:id", "id", user);
      if (rows.isEmpty()) return;
      Map<String, Object> u = rows.getFirst();
      String text =
          title
              + "\n\n👤 Username: <b>" + TelegramApi.html(or(u.get("username"), "—")) + "</b>"
              + "\n🪪 Name: " + TelegramApi.html(or(u.get("full_name"), "—"))
              + "\n📧 Email: " + TelegramApi.html(or(u.get("email"), "—"))
              + "\n🔐 Method: " + TelegramApi.html(method)
              + "\n🕒 " + timeLabel + ": " + ZonedDateTime.now(zone).format(TIME);
      outbox.message(null, chatId, text, null);
      outbox.flushInBackground();
    } catch (RuntimeException e) {
      // Alerts are best effort: they must never break registration or sign-in.
      log.warn("Admin alert could not be queued: {}", e.getClass().getSimpleName());
    }
  }

  private static String or(Object v, String fallback) {
    return v == null || v.toString().isBlank() ? fallback : v.toString();
  }
}
