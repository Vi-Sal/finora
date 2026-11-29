package com.finora.telegram;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finora.common.Db;
import java.time.Instant;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Transactional outbox for every outgoing Telegram call. Rows are written in the same database
 * transaction as the work that produced them and delivered afterwards with retries. Delivery is
 * at-least-once; financial operations never depend on it.
 */
@Service
public class TelegramOutbox {
  private static final Logger log = LoggerFactory.getLogger(TelegramOutbox.class);
  private static final int MAX_RETRIES = 6;
  private final java.util.concurrent.ExecutorService sender =
      java.util.concurrent.Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "telegram-outbox");
            t.setDaemon(true);
            return t;
          });
  private final Db db;
  private final TelegramApi api;
  private final TelegramProperties props;
  private final ObjectMapper json;

  public TelegramOutbox(Db db, TelegramApi api, TelegramProperties props, ObjectMapper json) {
    this.db = db;
    this.api = api;
    this.props = props;
    this.json = json;
  }

  /** Queues a Bot API call. A non-null dedupe key makes the enqueue idempotent. */
  public void enqueue(
      UUID account,
      long chatId,
      String kind,
      String method,
      Map<String, Object> body,
      String dedupeKey,
      Instant at) {
    var payload = new LinkedHashMap<String, Object>();
    payload.put("method", method);
    payload.put("body", body);
    String data;
    try {
      data = json.writeValueAsString(payload);
    } catch (Exception e) {
      throw new IllegalStateException("Unserializable Telegram message");
    }
    db.run(
        """
        insert into telegram_outbox(telegram_account_id,chat_id,notification_type,message_data,deduplication_key,scheduled_at)
        values(:a,:c,:k,cast(:d as jsonb),:key,coalesce(cast(:at as timestamptz),now()))
        on conflict(deduplication_key) do nothing
        """,
        "a",
        account,
        "c",
        chatId,
        "k",
        kind,
        "d",
        data,
        "key",
        dedupeKey,
        "at",
        at == null ? null : java.sql.Timestamp.from(at));
  }

  public void message(UUID account, long chatId, String text, Map<String, Object> keyboard) {
    for (String part : TelegramApi.split(text)) {
      var body = new LinkedHashMap<String, Object>();
      body.put("chat_id", chatId);
      body.put("text", part);
      body.put("parse_mode", "HTML");
      body.put("disable_web_page_preview", true);
      if (keyboard != null && part.equals(TelegramApi.split(text).getLast()))
        body.put("reply_markup", keyboard);
      enqueue(account, chatId, "REPLY", "sendMessage", body, null, null);
    }
  }

  public void edit(UUID account, long chatId, long messageId, String text, Map<String, Object> keyboard) {
    var body = new LinkedHashMap<String, Object>();
    body.put("chat_id", chatId);
    body.put("message_id", messageId);
    body.put("text", TelegramApi.split(text).getFirst());
    body.put("parse_mode", "HTML");
    body.put("disable_web_page_preview", true);
    if (keyboard != null) body.put("reply_markup", keyboard);
    enqueue(account, chatId, "EDIT", "editMessageText", body, null, null);
  }

  public void answer(String callbackId, String text) {
    var body = new LinkedHashMap<String, Object>();
    body.put("callback_query_id", callbackId);
    if (text != null) body.put("text", text);
    enqueue(null, 0, "CALLBACK", "answerCallbackQuery", body, "cb:" + callbackId, null);
  }

  /** Delivers right after the surrounding database transaction commits (never before). */
  public void flushAfterCommit() {
    if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
      org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
          new org.springframework.transaction.support.TransactionSynchronization() {
            @Override
            public void afterCommit() {
              // A separate thread: work done inside afterCommit would still join the finished
              // transaction and never be committed.
              sender.execute(TelegramOutbox.this::flush);
            }
          });
    else flush();
  }

  /** Like {@link #flushAfterCommit()} but never delivers on the caller's thread. */
  public void flushInBackground() {
    if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
      flushAfterCommit();
    else sender.execute(this::flush);
  }

  /** Delivers due messages. Safe to call concurrently: rows are claimed with SKIP LOCKED. */
  @Scheduled(fixedDelay = 5000, initialDelay = 4000)
  public void flush() {
    if (!props.ready()) return;
    com.finora.common.JobStatus.ok("telegram-outbox");
    for (int round = 0; round < 5; round++) {
      var due =
          db.rows(
              """
              update telegram_outbox set next_retry_at=now()+interval '2 minutes',updated_at=now()
              where id in (select id from telegram_outbox where delivery_status='PENDING' and scheduled_at<=now()
                and (next_retry_at is null or next_retry_at<=now()) order by scheduled_at limit 20 for update skip locked)
              returning id,telegram_account_id,chat_id,message_data::text data,retry_count,created_at
              """);
      if (due.isEmpty()) return;
      due = new ArrayList<>(due);
      due.sort(Comparator.comparing(r -> (java.sql.Timestamp) r.get("created_at")));
      for (var r : due) deliver(r);
    }
  }

  private void deliver(Map<String, Object> r) {
    UUID id = (UUID) r.get("id");
    try {
      var node = json.readTree((String) r.get("data"));
      @SuppressWarnings("unchecked")
      Map<String, Object> body = json.convertValue(node.path("body"), Map.class);
      var result = api.call(node.path("method").asText(), body);
      Long messageId = result.has("message_id") ? result.path("message_id").asLong() : null;
      db.run(
          "update telegram_outbox set delivery_status='SENT',sent_at=now(),telegram_message_id=:m,"
              + "message_data=jsonb_build_object('redacted',true),updated_at=now() where id=:id",
          "m",
          messageId,
          "id",
          id);
    } catch (TelegramApi.TelegramException ex) {
      int retries = ((Number) r.get("retry_count")).intValue() + 1;
      boolean give = ex.permanent || retries >= MAX_RETRIES;
      long wait = ex.retryAfter > 0 ? ex.retryAfter : (long) Math.min(600, Math.pow(2, retries) * 5);
      db.run(
          "update telegram_outbox set retry_count=:n,delivery_status=:s,sanitized_error=:e,"
              + "next_retry_at=now()+make_interval(secs=>:w),updated_at=now() where id=:id",
          "n",
          retries,
          "s",
          give ? "FAILED" : "PENDING",
          "e",
          ex.getMessage(),
          "w",
          (double) wait,
          "id",
          id);
      if (ex.blocked() && r.get("telegram_account_id") != null) {
        // The user blocked the bot: stop sending until they come back.
        db.run(
            "update telegram_accounts set status='BLOCKED',updated_at=now() where id=:a and"
                + " status='CONNECTED'",
            "a",
            r.get("telegram_account_id"));
        db.run(
            "update telegram_outbox set delivery_status='CANCELLED',updated_at=now() where"
                + " telegram_account_id=:a and delivery_status='PENDING'",
            "a",
            r.get("telegram_account_id"));
      }
      log.info("Telegram delivery {} ({})", give ? "failed" : "deferred", ex.code);
    } catch (Exception ex) {
      log.warn("Telegram delivery error: {}", ex.getClass().getSimpleName());
    }
  }
}
