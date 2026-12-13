package com.finora.telegram;

import com.fasterxml.jackson.databind.JsonNode;
import com.finora.common.Db;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Copies the user's current Telegram profile photo into {@code user_avatars} (Finora 1.10).
 *
 * <p>Best effort and off the request thread: a missing or hidden photo simply leaves the initials.
 * Only a small size is stored, never Telegram's file URL (it contains the bot token). Users who
 * turned "Use my Telegram photo" off are never fetched. The Telegram user id comes from the linked
 * account, or from the administrator's shared chat (private chat id = Telegram user id).
 */
@Service
public class TelegramAvatars {
  public static final int MAX_BYTES = 512 * 1024;
  private static final int TARGET_PX = 160;
  private static final Logger log = LoggerFactory.getLogger(TelegramAvatars.class);

  private final Db db;
  private final TelegramApi api;
  private final TelegramProperties props;
  private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "telegram-avatars");
            t.setDaemon(true);
            return t;
          });

  public TelegramAvatars(Db db, TelegramApi api, TelegramProperties props) {
    this.db = db;
    this.api = api;
    this.props = props;
  }

  /** Schedules a refresh once the surrounding transaction commits (or now, without one). */
  public void refreshAfterCommit(UUID user) {
    if (user == null) return;
    if (TransactionSynchronizationManager.isSynchronizationActive())
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              submit(user);
            }
          });
    else submit(user);
  }

  /** Called on bot activity: refreshes when the last check is older than a day. */
  public void refreshIfStale(UUID user) {
    var stale =
        db.rows(
            """
            select 1 from users where id=:u and use_telegram_photo
              and (avatar_checked_at is null or avatar_checked_at < now() - interval '1 day')
            """,
            "u", user);
    if (!stale.isEmpty()) refreshAfterCommit(user);
  }

  /** Picks up linked accounts that were never checked or not for a week (existing users too). */
  @Scheduled(fixedDelay = 3 * 60 * 60 * 1000L, initialDelay = 3 * 60 * 1000L)
  public void sweep() {
    if (!props.ready()) return;
    try {
      for (var r :
          db.rows(
              """
              select u.id from users u
              where u.use_telegram_photo and u.status not in ('DELETED')
                and (u.avatar_checked_at is null or u.avatar_checked_at < now() - interval '7 days')
                and (u.admin_telegram_chat_id is not null or exists (
                  select 1 from telegram_accounts a where a.user_id=u.id and a.status<>'DISCONNECTED'))
              order by u.avatar_checked_at nulls first limit 50
              """)) submit((UUID) r.get("id"));
    } catch (RuntimeException e) {
      log.warn("Avatar sweep failed: {}", e.getClass().getSimpleName());
    }
  }

  void submit(UUID user) {
    if (!props.ready() || !inFlight.add(user)) return;
    worker.execute(
        () -> {
          try {
            refresh(user);
          } catch (RuntimeException e) {
            log.warn("Avatar refresh failed: {}", e.getClass().getSimpleName());
          } finally {
            inFlight.remove(user);
          }
        });
  }

  /** Fetches and stores the current photo now (also used by tests). */
  public void refresh(UUID user) {
    var rows =
        db.rows(
            """
            select u.use_telegram_photo,coalesce(a.telegram_user_id,u.admin_telegram_chat_id) tg,av.telegram_file_unique_id fid
            from users u
              left join telegram_accounts a on a.user_id=u.id and a.status<>'DISCONNECTED'
              left join user_avatars av on av.user_id=u.id
            where u.id=:u
            """,
            "u", user);
    if (rows.isEmpty()) return;
    var r = rows.getFirst();
    if (!Boolean.TRUE.equals(r.get("use_telegram_photo")) || r.get("tg") == null) return;
    long tg = ((Number) r.get("tg")).longValue();
    db.run("update users set avatar_checked_at=now() where id=:u", "u", user);

    JsonNode photos = api.call("getUserProfilePhotos", Map.of("user_id", tg, "limit", 1));
    JsonNode sizes = photos == null ? null : photos.path("photos").path(0);
    if (sizes == null || !sizes.isArray() || sizes.isEmpty()) {
      // No photo, or hidden by the user's Telegram privacy settings.
      if (db.run("delete from user_avatars where user_id=:u", "u", user) > 0) db.changed(user, "AVATAR_UPDATED", user);
      return;
    }
    JsonNode pick = pick(sizes);
    String unique = pick.path("file_unique_id").asText(null);
    if (unique != null && unique.equals(r.get("fid"))) return; // unchanged
    if (pick.path("file_size").asInt(0) > MAX_BYTES) return;

    JsonNode file = api.call("getFile", Map.of("file_id", pick.path("file_id").asText()));
    String path = file == null ? null : file.path("file_path").asText(null);
    if (path == null) return;
    byte[] bytes = api.download(path, MAX_BYTES);
    String type = contentType(bytes);
    if (type == null) return;
    // The user may have opted out while we were downloading.
    db.run(
        """
        insert into user_avatars(user_id,content,content_type,source,telegram_file_unique_id,fetched_at,updated_at)
        select :u,:c,:t,'TELEGRAM',:f,now(),now() from users where id=:u and use_telegram_photo
        on conflict (user_id) do update set content=excluded.content,content_type=excluded.content_type,
          telegram_file_unique_id=excluded.telegram_file_unique_id,fetched_at=now(),updated_at=now()
        """,
        "u", user, "c", bytes, "t", type, "f", unique);
    db.changed(user, "AVATAR_UPDATED", user);
  }

  /** The smallest size at least {@value #TARGET_PX}px wide, else the largest available. */
  static JsonNode pick(JsonNode sizes) {
    JsonNode best = null;
    for (JsonNode s : sizes) {
      int w = Math.min(s.path("width").asInt(0), s.path("height").asInt(0));
      if (w >= TARGET_PX && (best == null || w < Math.min(best.path("width").asInt(0), best.path("height").asInt(0))))
        best = s;
    }
    return best != null ? best : sizes.get(sizes.size() - 1);
  }

  /** Only real JPEG or PNG images are stored, whatever Telegram's path says. */
  static String contentType(byte[] b) {
    if (b == null || b.length < 8) return null;
    if ((b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff) return "image/jpeg";
    if ((b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
    return null;
  }

  /** The stored photo for a user, or empty. */
  public Optional<Map<String, Object>> photo(UUID user) {
    var rows =
        db.rows(
            """
            select av.content,av.content_type,av.updated_at from user_avatars av join users u on u.id=av.user_id
            where av.user_id=:u and u.use_telegram_photo
            """,
            "u", user);
    return rows.stream().findFirst();
  }

  /** "Use my Telegram photo": off deletes the stored copy; on fetches it again. */
  public void setPreference(UUID user, boolean use) {
    db.run("update users set use_telegram_photo=:b,avatar_checked_at=null,updated_at=now() where id=:u", "b", use, "u", user);
    if (!use) db.run("delete from user_avatars where user_id=:u", "u", user);
    else refreshAfterCommit(user);
    db.audit(user, use ? "AVATAR_ENABLED" : "AVATAR_DISABLED", user);
  }
}
