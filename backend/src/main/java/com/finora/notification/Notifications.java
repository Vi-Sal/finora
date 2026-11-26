package com.finora.notification;

import com.finora.common.Db;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
public class Notifications {
  private final Db db;

  public Notifications(Db db) {
    this.db = db;
  }

  @GetMapping
  public List<Map<String, Object>> list() {
    return db.rows(
        "select * from notifications where user_id=:u order by created_at desc limit 100",
        "u",
        db.user());
  }

  @PatchMapping("/{id}/read")
  public void read(@PathVariable UUID id) {
    Db.changed(
        db.run(
            "update notifications set is_read=true where user_id=:u and id=:id",
            "u",
            db.user(),
            "id",
            id));
  }

  @PostMapping("/read-all")
  public void all() {
    db.run("update notifications set is_read=true where user_id=:u", "u", db.user());
  }

  public void send(UUID u, String kind, String title, String body, String path, String key) {
    db.run(
        """
        insert into notifications(user_id,kind,title,body,path,dedupe_key)
        select :u,:kind,:title,:body,:path,:key from user_preferences where user_id=:u and notifications_enabled
        on conflict(user_id,dedupe_key) do nothing
        """,
        "u",
        u,
        "kind",
        kind,
        "title",
        title,
        "body",
        body,
        "path",
        path,
        "key",
        key);
  }
}
