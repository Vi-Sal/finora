package com.finora.telegram;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finora.common.Db;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Durable inbox. An update is stored (unique per bot and update id) before it is acknowledged, then
 * processed by a small bounded pool under a lease. Interrupted or failed work is retried after a
 * restart; a redelivered update is ignored. Updates of the same chat are processed one at a time.
 */
@Service
public class TelegramInbox {
  private static final Logger log = LoggerFactory.getLogger(TelegramInbox.class);
  private static final int MAX_RETRIES = 5;
  private final Db db;
  private final ObjectMapper json;
  private final TelegramProperties props;
  private final TelegramBot bot;
  private final TelegramOutbox outbox;
  private final TelegramApi api;
  private final Environment env;
  private final Object[] stripes = new Object[64];
  private final ThreadPoolExecutor pool =
      new ThreadPoolExecutor(
          2, 2, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(200), new ThreadPoolExecutor.DiscardPolicy());
  private volatile boolean polling;

  public TelegramInbox(
      Db db,
      ObjectMapper json,
      TelegramProperties props,
      @Lazy TelegramBot bot,
      TelegramOutbox outbox,
      TelegramApi api,
      Environment env) {
    this.db = db;
    this.json = json;
    this.props = props;
    this.bot = bot;
    this.outbox = outbox;
    this.api = api;
    this.env = env;
    for (int i = 0; i < stripes.length; i++) stripes[i] = new Object();
  }

  static String typeOf(JsonNode u) {
    for (String t :
        List.of("message", "edited_message", "callback_query", "my_chat_member", "channel_post"))
      if (u.has(t)) return t;
    return "unsupported";
  }

  static long userOf(JsonNode u) {
    for (String t : List.of("message", "edited_message", "callback_query", "my_chat_member"))
      if (u.has(t)) return u.path(t).path("from").path("id").asLong(0);
    return 0;
  }

  /** Stores an update. Returns false when it was already received (redelivery). */
  public boolean accept(JsonNode update) {
    if (!update.path("update_id").canConvertToLong())
      throw new IllegalArgumentException("Missing update_id");
    String type = typeOf(update);
    boolean supported = !type.equals("unsupported") && !type.equals("channel_post") && !type.equals("edited_message");
    var rows =
        db.rows(
            """
            insert into telegram_updates(bot_identity,telegram_update_id,telegram_user_id,update_type,processing_payload,processing_status)
            values(:b,:id,:u,:t,cast(:p as jsonb),:s) on conflict(bot_identity,telegram_update_id) do nothing returning id
            """,
            "b",
            props.username,
            "id",
            update.path("update_id").asLong(),
            "u",
            userOf(update),
            "t",
            type,
            "p",
            supported ? update.toString() : null,
            "s",
            supported ? "RECEIVED" : "IGNORED");
    if (rows.isEmpty()) return false;
    if (supported) submit((UUID) rows.getFirst().get("id"));
    return true;
  }

  public void submit(UUID id) {
    pool.execute(() -> process(id));
  }

  /** Claims the update under a lease, handles it and records the outcome. */
  public void process(UUID id) {
    var claimed =
        db.rows(
            """
            update telegram_updates set processing_status='PROCESSING',processing_lease_until=now()+interval '2 minutes'
            where id=:id and (processing_status='RECEIVED'
              or (processing_status='FAILED' and next_retry_at<=now())
              or (processing_status='PROCESSING' and processing_lease_until<now()))
            returning processing_payload::text payload,telegram_user_id,retry_count
            """,
            "id",
            id);
    if (claimed.isEmpty() || claimed.getFirst().get("payload") == null) return;
    long user = ((Number) claimed.getFirst().get("telegram_user_id")).longValue();
    try {
      JsonNode update = json.readTree((String) claimed.getFirst().get("payload"));
      synchronized (stripes[(int) Math.floorMod(user, (long) stripes.length)]) {
        bot.handle(update);
      }
      // Processed: drop the raw payload (retention), keep the id for duplicate detection.
      db.run(
          "update telegram_updates set processing_status='DONE',processed_at=now(),processing_payload=null,"
              + "processing_lease_until=null where id=:id",
          "id",
          id);
    } catch (Exception ex) {
      int retries = ((Number) claimed.getFirst().get("retry_count")).intValue() + 1;
      log.warn("Telegram update processing failed ({})", ex.getClass().getSimpleName());
      db.run(
          "update telegram_updates set processing_status='FAILED',retry_count=:n,sanitized_error=:e,"
              + "processing_lease_until=null,next_retry_at=case when :n<:max then now()+make_interval(secs=>:w) end"
              + (retries >= MAX_RETRIES ? ",processing_payload=null" : "")
              + " where id=:id",
          "n",
          retries,
          "max",
          MAX_RETRIES,
          "w",
          (double) (10 * retries * retries),
          "e",
          ex.getClass().getSimpleName(),
          "id",
          id);
    }
    outbox.flush();
  }

  /** Startup and periodic recovery of received, failed-retryable and abandoned updates. */
  @Scheduled(fixedDelay = 15000, initialDelay = 5000)
  public void recover() {
    if (!props.ready()) return;
    for (var r :
        db.rows(
            """
            select id from telegram_updates where (processing_status='RECEIVED' and created_at<now()-interval '10 seconds')
              or (processing_status='FAILED' and next_retry_at<=now())
              or (processing_status='PROCESSING' and processing_lease_until<now())
            order by created_at limit 50
            """)) submit((UUID) r.get("id"));
    db.run(
        "delete from telegram_updates where processing_status in ('DONE','IGNORED') and created_at<now()-interval '30 days'");
  }

  // ------------------------------------------------------------------ local development polling

  @EventListener(ApplicationReadyEvent.class)
  public void startPolling() {
    if (!props.ready() || !props.polling()) return;
    if (Arrays.asList(env.getActiveProfiles()).contains("prod")) {
      log.warn("TELEGRAM_MODE=polling is ignored in production; use the webhook");
      return;
    }
    try {
      if (!api.call("getWebhookInfo", Map.of()).path("url").asText("").isEmpty()) {
        log.warn("A Telegram webhook is registered; local polling will not override it");
        return;
      }
    } catch (TelegramApi.TelegramException ex) {
      log.warn("Telegram polling unavailable ({})", ex.code);
      return;
    }
    polling = true;
    Thread t = new Thread(this::poll, "telegram-poller");
    t.setDaemon(true);
    t.start();
    log.info("Telegram long polling started for local development");
  }

  private void poll() {
    long offset = 0;
    while (polling) {
      try {
        var updates =
            api.call(
                "getUpdates",
                Map.of(
                    "offset", offset,
                    "timeout", 25,
                    "allowed_updates", List.of("message", "callback_query", "my_chat_member")));
        for (JsonNode u : updates) {
          accept(u);
          offset = Math.max(offset, u.path("update_id").asLong() + 1);
        }
      } catch (TelegramApi.TelegramException ex) {
        if (ex.permanent) {
          log.warn("Telegram polling stopped ({})", ex.code);
          polling = false;
          return;
        }
        sleep(ex.retryAfter > 0 ? ex.retryAfter * 1000L : 3000);
      } catch (RuntimeException ex) {
        log.warn("Telegram polling error ({})", ex.getClass().getSimpleName());
        sleep(3000);
      }
    }
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @jakarta.annotation.PreDestroy
  void stop() {
    polling = false;
    pool.shutdown();
  }
}
