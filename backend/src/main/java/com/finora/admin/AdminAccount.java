package com.finora.admin;

import com.finora.common.Db;
import com.finora.security.Usernames;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** The administrator's own profile (the personal /users/me endpoints are USER-only). */
@RestController
@RequestMapping("/api/v1/admin/profile")
public class AdminAccount {
  private final Db db;
  private final AdminAudit audit;

  public AdminAccount(Db db, AdminAudit audit) {
    this.db = db;
    this.audit = audit;
  }

  public record Update(String full_name) {}

  @PatchMapping
  @PreAuthorize("hasAuthority('ADMIN_PROFILE_MANAGE_OWN')")
  @Transactional
  public Map<String, Object> update(@RequestBody Update body) {
    var id = AdminAudit.actor();
    var before = db.row("select full_name from users where id=:u", "u", id);
    String name = Usernames.fullName(body.full_name());
    db.run("update users set full_name=:n,version=version+1,updated_at=now() where id=:u", "n", name, "u", id);
    audit.success("ADMIN_SETTINGS_UPDATED", "ACCOUNT", null, null, before, Map.of("full_name", name));
    return Map.of("full_name", name);
  }
}
