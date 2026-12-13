package com.finora.user;

import com.finora.common.Db;
import com.finora.telegram.TelegramAvatars;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** The signed-in account's own profile photo (copied from Telegram, Finora 1.10). */
@RestController
@RequestMapping("/api/v1/account")
public class Avatars {
  private final Db db;
  private final TelegramAvatars avatars;

  public Avatars(Db db, TelegramAvatars avatars) {
    this.db = db;
    this.avatars = avatars;
  }

  @GetMapping("/avatar")
  public ResponseEntity<byte[]> avatar() {
    return serve(avatars.photo(db.user()).orElse(null));
  }

  public record Preference(Boolean use_telegram_photo) {}

  @PatchMapping("/avatar-preference")
  @org.springframework.transaction.annotation.Transactional
  public Map<String, Object> preference(@RequestBody Preference body) {
    Db.require(body != null && body.use_telegram_photo() != null, "Choose whether to use your Telegram photo");
    avatars.setPreference(db.user(), body.use_telegram_photo());
    return Map.of("use_telegram_photo", body.use_telegram_photo());
  }

  /** Image bytes with a private cache; callers add {@code ?v=avatar_version} to bust it. */
  public static ResponseEntity<byte[]> serve(Map<String, Object> photo) {
    if (photo == null) return ResponseEntity.notFound().build();
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType((String) photo.get("content_type")))
        .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
        .header("Content-Disposition", "inline")
        .body((byte[]) photo.get("content"));
  }
}
