package com.finora.category;

import com.finora.common.Db;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Global categories (Finora 2.1, V14). The administrator maintains templates in
 * {@code global_categories}; every USER account holds its own linked copy in {@code categories}
 * ({@code global_category_id}), so all owner-qualified foreign keys stay as they are.
 *
 * <p>Categories carry no money: these methods never touch transactions, entries or balances, and
 * never delete a category (archiving keeps history intact). If a user already has a category with
 * the same type and name, that category is linked instead of creating a duplicate.
 */
@Service
public class GlobalCategories {
  private final Db db;

  public GlobalCategories(Db db) {
    this.db = db;
  }

  private static final String COPY =
      """
      insert into categories(user_id,name,type,color,icon,global_category_id)
      select u.user_id,g.name,g.type,g.color,g.icon,g.id
      from global_categories g cross join (%s) u
      where not g.archived %s
        and not exists (select 1 from categories c where c.user_id=u.user_id and c.global_category_id=g.id)
      on conflict (user_id,type,name) do update set global_category_id=excluded.global_category_id
        where categories.global_category_id is null
      """;
  private static final String USERS = "select user_id from user_roles where role_id=1";

  /** Gives one account a copy of every active global category it doesn't have yet. Idempotent. */
  public int provision(Object user) {
    return db.run(String.format(COPY, "select cast(:u as uuid) as user_id", ""), "u", user);
  }

  /** Gives every USER account a copy of one global category. Returns the number of rows touched. */
  public int distribute(UUID global) {
    return db.run(String.format(COPY, USERS, "and g.id=:g"), "g", global);
  }

  /**
   * Applies the template's name, icon and colour to every linked copy. A user who already has
   * another category with the new name keeps the old name on their copy (no unique-key clash).
   */
  public int propagate(UUID global) {
    return db.run(
        """
        update categories c set name=g.name, icon=g.icon, color=g.color, updated_at=now()
        from global_categories g
        where g.id=:g and c.global_category_id=g.id
          and not exists (select 1 from categories o where o.user_id=c.user_id and o.type=c.type
                          and o.name=g.name and o.id<>c.id)
        """,
        "g", global);
  }

  /** Hides (archived=true) or shows every linked copy. History and references are untouched. */
  public int setArchived(UUID global, boolean archived) {
    return db.run(
        "update categories set archived=:a, updated_at=now() where global_category_id=:g",
        "g", global, "a", archived);
  }
}
