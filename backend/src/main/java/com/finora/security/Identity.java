package com.finora.security;

import com.finora.category.GlobalCategories;
import com.finora.common.Db;
import org.springframework.stereotype.Service;

/** Default data (preferences and categories) for a new Finora account. */
@Service
public class Identity {
  private final Db db;
  private final GlobalCategories globals;

  public Identity(Db db, GlobalCategories globals) {
    this.db = db;
    this.globals = globals;
  }

  /**
   * Creates preferences and default categories once for a newly provisioned account. Since Finora
   * 2.1 (V15) the defaults are the administrator's active global categories, so a category the
   * administrator archived or added is reflected for new accounts too.
   */
  public void seedDefaults(Object id) {
    if (db.run("insert into user_preferences(user_id) values(:id) on conflict do nothing", "id", id)
        == 1) globals.provision(id);
  }
}
