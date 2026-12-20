package com.finora.category;

import com.finora.common.Db;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/categories")
public class Categories {
  private final Db db;
  private final GlobalCategories globals;

  public Categories(Db db, GlobalCategories globals) {
    this.db = db;
    this.globals = globals;
  }

  /** Global categories are managed by the administrator; users can only mark them as favourite. */
  private boolean isGlobal(UUID id) {
    return Boolean.TRUE.equals(
        db.rows(
                "select global_category_id is not null as g from categories where user_id=:u and id=:id",
                "u", db.user(), "id", id)
            .stream()
            .findFirst()
            .map(r -> r.get("g"))
            .orElse(false));
  }

  public record Category(
      @NotBlank @Size(max = 100) String name,
      @NotNull @Pattern(regexp = "INCOME|EXPENSE") String type,
      @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
      String icon,
      boolean favorite) {}

  @GetMapping
  @Transactional
  public List<Map<String, Object>> list() {
    // Picks up global categories added since this account was created (idempotent).
    globals.provision(db.user());
    return db.rows(
        "select c.*,exists(select 1 from global_categories gc where gc.id=c.global_category_id and gc.created_by is null and gc.name=c.name) as builtin_category, c.global_category_id is not null as is_global from categories c"
            + " where c.user_id=:u order by c.archived,c.favorite desc,c.name",
        "u",
        db.user());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, UUID> create(@Valid @RequestBody Category c) {
    return Map.of(
        "id",
        db.insert(
            "insert into categories(user_id,name,type,color,icon,favorite)"
                + " values(:u,:n,:t,:c,:i,:f) returning id",
            "u",
            db.user(),
            "n",
            c.name(),
            "t",
            c.type(),
            "c",
            Objects.toString(c.color(), "#2563eb"),
            "i",
            Objects.toString(c.icon(), "Tag"),
            "f",
            c.favorite()));
  }

  @PutMapping("/{id}")
  public void edit(@PathVariable UUID id, @Valid @RequestBody Category c) {
    if (isGlobal(id)) {
      Db.changed(
          db.run(
              "update categories set favorite=:f,updated_at=now() where user_id=:u and id=:id",
              "u", db.user(), "id", id, "f", c.favorite()));
      return;
    }
    Db.changed(
        db.run(
            "update categories set"
                + " name=:n,color=coalesce(:c,color),icon=coalesce(:i,icon),favorite=:f,updated_at=now()"
                + " where user_id=:u and id=:id and type=:t",
            "u",
            db.user(),
            "id",
            id,
            "n",
            c.name(),
            "t",
            c.type(),
            "c",
            c.color(),
            "i",
            c.icon(),
            "f",
            c.favorite()));
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void archive(@PathVariable UUID id) {
    if (isGlobal(id))
      throw new ResponseStatusException(
          HttpStatus.FORBIDDEN, "This is a Finora global category; only the administrator can archive it.");
    Db.changed(
        db.run(
            "update categories set archived=true where user_id=:u and id=:id",
            "u",
            db.user(),
            "id",
            id));
  }
}
