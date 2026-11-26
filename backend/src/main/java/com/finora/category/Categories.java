package com.finora.category;

import com.finora.common.Db;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/categories")
public class Categories {
  private final Db db;

  public Categories(Db db) {
    this.db = db;
  }

  public record Category(
      @NotBlank @Size(max = 100) String name,
      @NotNull @Pattern(regexp = "INCOME|EXPENSE") String type,
      @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
      String icon,
      boolean favorite) {}

  @GetMapping
  public List<Map<String, Object>> list() {
    return db.rows(
        "select * from categories where user_id=:u order by archived,favorite desc,name",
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
    Db.changed(
        db.run(
            "update categories set archived=true where user_id=:u and id=:id",
            "u",
            db.user(),
            "id",
            id));
  }
}
