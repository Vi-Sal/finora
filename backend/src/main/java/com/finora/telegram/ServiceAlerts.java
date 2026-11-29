package com.finora.telegram;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Posts "service started" and "service stopping" alerts to the admin chat (TELEGRAM_ADMIN_CHAT_ID)
 * so the owner can monitor restarts, deploys and Render spin-downs.
 *
 * <p>The start alert goes through the durable outbox. The stop alert is sent directly and
 * synchronously (at most 5 s) as the very first shutdown step, while the network and Telegram
 * client still work; Render allows about 30 s after SIGTERM. A crash or a forced kill sends no stop
 * alert, so a start alert without a preceding stop alert means the previous run ended abruptly.
 * Switch off with TELEGRAM_ADMIN_SERVICE_ALERTS=false (for example on a development machine).
 */
@Component
public class ServiceAlerts implements SmartLifecycle {
  private static final Logger log = LoggerFactory.getLogger(ServiceAlerts.class);
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ENGLISH);

  private final AdminAlerts admin;
  private final TelegramOutbox outbox;
  private final TelegramApi api;
  private final boolean enabled;
  private final ZoneId zone;
  private final String environment, url, commit, instance;
  private final Instant bootedAt = Instant.now();
  private volatile boolean running;

  public ServiceAlerts(
      AdminAlerts admin,
      TelegramOutbox outbox,
      TelegramApi api,
      Environment env,
      @Value("${TELEGRAM_ADMIN_SERVICE_ALERTS:true}") boolean enabled,
      @Value("${TELEGRAM_ADMIN_TIMEZONE:Asia/Phnom_Penh}") String zone,
      @Value("${APP_BASE_URL:http://localhost:8080}") String url,
      @Value("${RENDER_GIT_COMMIT:}") String commit,
      @Value("${RENDER_INSTANCE_ID:}") String instance) {
    this.admin = admin;
    this.outbox = outbox;
    this.api = api;
    this.enabled = enabled;
    this.zone = ZoneId.of(zone);
    var profiles = env.getActiveProfiles();
    this.environment = profiles.length == 0 ? "local" : String.join(",", profiles);
    this.url = url.replaceAll("/+$", "");
    this.commit = commit.length() > 7 ? commit.substring(0, 7) : commit;
    this.instance = instance;
  }

  private boolean active() {
    return enabled && admin.enabled();
  }

  // ------------------------------------------------------------------ start

  @EventListener
  public void ready(ApplicationReadyEvent e) {
    if (!active()) return;
    try {
      long seconds = e.getTimeTaken() == null ? 0 : e.getTimeTaken().toSeconds();
      outbox.message(null, admin.chatId(), text("🟢 <b>Finora started</b>", "⏱ Startup: " + seconds + " s"), null);
      outbox.flushInBackground();
    } catch (RuntimeException ex) {
      log.warn("Start alert could not be queued: {}", ex.getClass().getSimpleName());
    }
  }

  // ------------------------------------------------------------------ stop

  @Override
  public void start() {
    running = true;
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  /** Stops first (highest phase), before the web server, schedulers and database pool. */
  @Override
  public int getPhase() {
    return Integer.MAX_VALUE;
  }

  @Override
  public void stop() {
    running = false;
    if (!active()) return;
    var body = new LinkedHashMap<String, Object>();
    body.put("chat_id", admin.chatId());
    body.put("text", text("🔴 <b>Finora stopping</b>", "⏱ Uptime: " + uptime()));
    body.put("parse_mode", "HTML");
    try {
      CompletableFuture.runAsync(() -> api.call("sendMessage", body)).get(5, TimeUnit.SECONDS);
    } catch (Exception ex) {
      log.warn("Stop alert could not be sent: {}", ex.getClass().getSimpleName());
    }
  }

  // ------------------------------------------------------------------ text

  String text(String title, String extra) {
    var sb = new StringBuilder(title).append("\n\n");
    sb.append("🌐 Environment: ").append(TelegramApi.html(environment)).append('\n');
    sb.append("🔗 URL: ").append(TelegramApi.html(url)).append('\n');
    if (!commit.isBlank()) sb.append("📦 Commit: <code>").append(TelegramApi.html(commit)).append("</code>\n");
    if (!instance.isBlank()) sb.append("🖥 Instance: <code>").append(TelegramApi.html(instance)).append("</code>\n");
    sb.append(extra).append('\n');
    sb.append("🕒 Time: ").append(ZonedDateTime.now(zone).format(TIME));
    return sb.toString();
  }

  String uptime() {
    var d = Duration.between(bootedAt, Instant.now());
    long days = d.toDays(), hours = d.toHoursPart(), minutes = d.toMinutesPart();
    if (days > 0) return days + "d " + hours + "h " + minutes + "m";
    if (hours > 0) return hours + "h " + minutes + "m";
    return minutes + "m " + d.toSecondsPart() + "s";
  }
}
