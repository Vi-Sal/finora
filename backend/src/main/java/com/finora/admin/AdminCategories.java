package com.finora.admin;

import com.finora.category.GlobalCategories;
import com.finora.common.Db;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Global income and expense categories (Finora 2.1). The administrator defines a category once and
 * every personal account gets its own linked copy to pick when recording transactions, budgets and
 * recurring payments.
 *
 * <p>This is reference data, not financial data: no amount, balance or ledger entry is read or
 * written here (the list only counts how many recorded transactions use each category), and nothing
 * is ever deleted. Archiving hides the category from selection
 * while past records keep pointing at it. Every change is written to the admin audit log.
 */
@RestController
@RequestMapping("/api/v1/admin/categories")
public class AdminCategories {
  private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
  private static final Set<String> TYPES = Set.of("INCOME", "EXPENSE");
  private static final Set<String> ICONS =
      Set.of("Tag", "Wallet", "Briefcase", "Gift", "Utensils", "Car", "Home", "ShoppingBag", "Heart",
          "GraduationCap", "Plane", "Zap", "Smartphone", "Film", "PiggyBank", "TrendingUp", "Coins");

  private final Db db;
  private final GlobalCategories globals;
  private final AdminAudit audit;

  public AdminCategories(Db db, GlobalCategories globals, AdminAudit audit) {
    this.db = db;
    this.globals = globals;
    this.audit = audit;
  }

  public record Body(String name, String type, String color, String icon, Long version) {}

  @GetMapping
  @PreAuthorize("hasAuthority('CATEGORY_GLOBAL_MANAGE')")
  @Transactional(readOnly = true)
  public List<Map<String, Object>> list() {
    // Counts only (no amounts): how many accounts hold the category, how many recorded (POSTED)
    // transactions use it, and how many people have used it at least once.
    return db.rows(
        """
        with copies as (
          select global_category_id gid, count(*) n from categories
          where global_category_id is not null group by global_category_id),
        used as (
          select c.global_category_id gid, count(t.id) tx, count(distinct t.user_id) users
          from categories c
          join transactions t on t.user_id=c.user_id and t.category_id=c.id and t.status='POSTED'
          where c.global_category_id is not null group by c.global_category_id)
        select g.id,g.name,g.type,g.icon,g.color,g.archived,g.version,g.created_at,g.updated_at,
               g.created_by is null as builtin,
               coalesce(copies.n,0) as accounts,
               coalesce(used.tx,0) as transactions,
               coalesce(used.users,0) as users_using
        from global_categories g
        left join copies on copies.gid=g.id
        left join used on used.gid=g.id
        order by g.archived, g.type, coalesce(used.tx,0) desc, lower(g.name)
        """);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("hasAuthority('CATEGORY_GLOBAL_MANAGE')")
  @Transactional
  public Map<String, Object> create(@RequestBody Body b) {
    String name = name(b.name()), type = type(b.type());
    UUID id;
    try {
      id = db.insert(
          "insert into global_categories(name,type,color,icon,created_by) values(:n,:t,:c,:i,:by) returning id",
          "n", name, "t", type, "c", color(b.color()), "i", icon(b.icon()), "by", AdminAudit.actor());
    } catch (DuplicateKeyException e) {
      throw duplicate();
    }
    int accounts = globals.distribute(id);
    var after = snapshot(id);
    after.put("accounts", accounts);
    audit.success("GLOBAL_CATEGORY_CREATED", "CATEGORIES", null, null, null, after);
    db.changed(AdminAudit.actor(), "GLOBAL_CATEGORY_CREATED", id);
    return row(id);
  }

  @PutMapping("/{id}")
  @PreAuthorize("hasAuthority('CATEGORY_GLOBAL_MANAGE')")
  @Transactional
  public Map<String, Object> update(@PathVariable UUID id, @RequestBody Body b) {
    var before = snapshot(id);
    if (b.version() == null) throw bad("Reload and try again (missing version).");
    int n;
    try {
      // The type is fixed after creation: existing transactions depend on it.
      n = db.run(
          """
          update global_categories set name=:n,color=:c,icon=:i,version=version+1,updated_at=now()
          where id=:id and version=:v
          """,
          "n", name(b.name()), "c", color(b.color()), "i", icon(b.icon()), "id", id, "v", b.version());
    } catch (DuplicateKeyException e) {
      throw duplicate();
    }
    if (n == 0)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Someone changed this category meanwhile. Reload and try again.");
    int accounts = globals.propagate(id);
    var after = snapshot(id);
    after.put("accounts_updated", accounts);
    audit.success("GLOBAL_CATEGORY_UPDATED", "CATEGORIES", null, null, before, after);
    db.changed(AdminAudit.actor(), "GLOBAL_CATEGORY_UPDATED", id);
    return row(id);
  }

  @PostMapping("/{id}/archive")
  @PreAuthorize("hasAuthority('CATEGORY_GLOBAL_MANAGE')")
  @Transactional
  public Map<String, Object> archive(@PathVariable UUID id) {
    return setArchived(id, true);
  }

  @PostMapping("/{id}/restore")
  @PreAuthorize("hasAuthority('CATEGORY_GLOBAL_MANAGE')")
  @Transactional
  public Map<String, Object> restore(@PathVariable UUID id) {
    return setArchived(id, false);
  }

  private Map<String, Object> setArchived(UUID id, boolean archived) {
    var before = snapshot(id);
    db.run(
        "update global_categories set archived=:a,version=version+1,updated_at=now() where id=:id",
        "a", archived, "id", id);
    globals.setArchived(id, archived);
    // Accounts created while it was archived get their copy now.
    if (!archived) globals.distribute(id);
    audit.success(archived ? "GLOBAL_CATEGORY_ARCHIVED" : "GLOBAL_CATEGORY_RESTORED", "CATEGORIES", null, null, before, snapshot(id));
    db.changed(AdminAudit.actor(), archived ? "GLOBAL_CATEGORY_ARCHIVED" : "GLOBAL_CATEGORY_RESTORED", id);
    return row(id);
  }

  private Map<String, Object> row(UUID id) {
    return list().stream().filter(r -> id.equals(r.get("id"))).findFirst().orElseThrow();
  }

  private LinkedHashMap<String, Object> snapshot(UUID id) {
    return new LinkedHashMap<>(
        db.row("select name,type,icon,color,archived from global_categories where id=:id", "id", id));
  }

  private static String name(String v) {
    String s = v == null ? "" : v.strip().replaceAll("\\s+", " ");
    if (s.isEmpty() || s.length() > 100) throw bad("Name must be 1 to 100 characters.");
    return s;
  }

  private static String type(String v) {
    if (v == null || !TYPES.contains(v)) throw bad("Type must be INCOME or EXPENSE.");
    return v;
  }

  private static String color(String v) {
    if (v == null || v.isBlank()) return "#2563EB";
    if (!COLOR.matcher(v).matches()) throw bad("Colour must look like #2563EB.");
    return v;
  }

  private static String icon(String v) {
    if (v == null || v.isBlank()) return "Tag";
    if (!ICONS.contains(v)) throw bad("Unknown icon.");
    return v;
  }

  private static ResponseStatusException bad(String m) {
    return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, m);
  }

  private static ResponseStatusException duplicate() {
    return new ResponseStatusException(HttpStatus.CONFLICT, "A global category with this name and type already exists.");
  }
}
