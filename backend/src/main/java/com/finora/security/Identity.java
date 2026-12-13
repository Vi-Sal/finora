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

  /** Creates preferences and default categories once for a newly provisioned account. */
  public void seedDefaults(Object id) {
    if (db.run("insert into user_preferences(user_id) values(:id) on conflict do nothing", "id", id)
        == 1) {
      seed(
          id,
          "INCOME",
          "Salary|Overtime|Bonus|Freelance|Business income|Interest|Investment income|Gifts|Other"
              + " income");
      seed(
          id,
          "EXPENSE",
          "Food & dining|Transportation|Fuel|Shopping|Family"
              + " support|Housing|Electricity|Water|Internet|Mobile"
              + " top-up|Entertainment|Education|Healthcare|Subscriptions|Travel|Gifts|Other"
              + " expenses");
      // Finora 2.1: plus the administrator's global categories (same-named defaults are linked).
      globals.provision(id);
    }
  }

  private void seed(Object u, String type, String names) {
    String[] palette = {"#3485ef", "#38bdf8", "#a78bfa", "#f59e0b", "#34bca2", "#fb7185"};
    int i = 0;
    for (String name : names.split("\\|"))
      db.run(
          "insert into categories(user_id,name,type,color) values(:u,:n,:t,:c)",
          "u",
          u,
          "n",
          name,
          "t",
          type,
          "c",
          palette[i++ % palette.length]);
  }
}
