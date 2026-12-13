package com.finora.user;

import static com.finora.common.Db.require;

import com.finora.common.Db;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * Finora 2.0 appearance preferences of the signed-in account (any role, including the
 * administrator). Display only: nothing here reads or writes financial data, so it deliberately
 * does not take {@code Db.lock}. Light/dark/system, density and "hide balances by default" stay in
 * {@code user_preferences} (theme, dashboard_layout, privacy) for backward compatibility; the rest
 * lives in {@code user_appearance} (V13). Every value is validated against a fixed list.
 */
@RestController
@RequestMapping("/api/v1/account/appearance")
@Transactional
public class Appearance {
  static final Set<String> THEMES = Set.of("GLACIER", "RETRO_ARCADE");
  static final Set<String> MODES = Set.of("LIGHT", "DARK", "SYSTEM");
  static final Set<String> GLASS = Set.of("OFF", "SUBTLE", "BALANCED", "IMMERSIVE");
  static final Set<String> GLACIER_BACKGROUNDS =
      Set.of("THEME_DEFAULT", "GLACIER_FLOW", "OCEAN_MIST", "MIDNIGHT_WAVES", "CRYSTAL_BLOOM", "MINIMAL_FROST", "SOLID");
  static final Set<String> RETRO_BACKGROUNDS =
      Set.of("THEME_DEFAULT", "RETRO_CLASSIC", "BLUE_SKY", "COMIC_PAPER", "RETRO_MIDNIGHT", "MINIMAL_POP", "SOLID");
  static final Set<String> ILLUSTRATIONS = Set.of("FULL", "MINIMAL", "NONE");
  static final Set<String> SWITCH = Set.of("ON", "OFF", "SYSTEM");
  static final Set<String> MOTION = Set.of("STANDARD", "REDUCED", "SYSTEM");
  static final Set<String> SIDEBAR = Set.of("EXPANDED", "COLLAPSED", "REMEMBER");
  static final Set<String> DENSITY = Set.of("COMFORTABLE", "COMPACT");

  private final Db db;

  public Appearance(Db db) {
    this.db = db;
  }

  @GetMapping
  @Transactional(readOnly = true)
  public Map<String, Object> get() {
    return read(db.user());
  }

  /** Partial update; returns the full, current appearance (with a new {@code version}). */
  @PatchMapping
  public Map<String, Object> update(@RequestBody Map<String, Object> body) {
    UUID u = db.user();
    require(body != null && !body.isEmpty(), "Choose an appearance setting");
    var columns = new LinkedHashMap<String, Object>();
    for (var e : body.entrySet()) {
      Object v = e.getValue();
      switch (e.getKey()) {
        case "theme" -> columns.put("theme", pick(v, THEMES, "theme"));
        case "glass_intensity" -> columns.put("glass_intensity", pick(v, GLASS, "glass intensity"));
        case "illustration_mode" -> columns.put("illustration_mode", pick(v, ILLUSTRATIONS, "illustration setting"));
        case "background_animation" -> columns.put("background_animation", pick(v, SWITCH, "background animation"));
        case "motion_preference" -> columns.put("motion_preference", pick(v, MOTION, "motion setting"));
        case "sidebar_mode" -> columns.put("sidebar_mode", pick(v, SIDEBAR, "sidebar setting"));
        case "sidebar_collapsed" -> columns.put("sidebar_collapsed", bool(v));
        case "backgrounds" -> {
          require(v instanceof Map<?, ?>, "Choose a background");
          for (var b : ((Map<?, ?>) v).entrySet()) {
            String theme = String.valueOf(b.getKey());
            if (theme.equals("GLACIER")) columns.put("glacier_background", pick(b.getValue(), GLACIER_BACKGROUNDS, "background"));
            else if (theme.equals("RETRO_ARCADE")) columns.put("retro_background", pick(b.getValue(), RETRO_BACKGROUNDS, "background"));
            else require(false, "Unknown theme");
          }
        }
        case "appearance_mode" -> {
          String mode = pick(v, MODES, "appearance");
          db.run("update user_preferences set theme=:t where user_id=:u", "t", mode.toLowerCase(Locale.ROOT), "u", u);
        }
        case "interface_density" -> {
          String d = pick(v, DENSITY, "density");
          db.run("update user_preferences set dashboard_layout=:d where user_id=:u", "d", d.toLowerCase(Locale.ROOT), "u", u);
        }
        case "hide_balances_by_default" ->
            db.run("update user_preferences set privacy=:p where user_id=:u", "p", bool(v), "u", u);
        default -> require(false, "Unknown appearance setting");
      }
    }
    if (columns.containsKey("motion_preference"))
      db.run("update user_preferences set reduced_motion=:r where user_id=:u", "r", "REDUCED".equals(columns.get("motion_preference")), "u", u);
    // Column names come only from the fixed switch above, never from the request.
    var args = new LinkedHashMap<String, Object>(columns);
    args.put("u", u);
    String names = String.join(",", columns.keySet());
    String values = columns.keySet().stream().map(c -> ":" + c).reduce((a, b) -> a + "," + b).orElse("");
    String sets = columns.keySet().stream().map(c -> c + "=excluded." + c).reduce((a, b) -> a + "," + b).orElse("");
    db.jdbc
        .sql(
            "insert into user_appearance(user_id,version" + (names.isEmpty() ? "" : "," + names) + ") values(:u,1"
                + (values.isEmpty() ? "" : "," + values) + ") on conflict (user_id) do update set "
                + (sets.isEmpty() ? "" : sets + ",") + "version=user_appearance.version+1,updated_at=now()")
        .params(args)
        .update();
    db.changed(u, "APPEARANCE_UPDATED", u);
    return read(u);
  }

  /** Restores appearance defaults only; financial data and other settings are untouched. */
  @PostMapping("/reset")
  public Map<String, Object> reset() {
    UUID u = db.user();
    db.run("delete from user_appearance where user_id=:u", "u", u);
    db.run(
        "update user_preferences set theme='system',dashboard_layout='comfortable',privacy=false,reduced_motion=false where user_id=:u",
        "u", u);
    db.changed(u, "APPEARANCE_UPDATED", u);
    return read(u);
  }

  /** The account's appearance with defaults filled in (also embedded in /auth/me). */
  public Map<String, Object> read(UUID u) {
    var r = db.row(
        """
        select upper(coalesce(p.theme,'system')) appearance_mode,upper(coalesce(p.dashboard_layout,'comfortable')) density,
          coalesce(p.privacy,false) hide,coalesce(p.reduced_motion,false) reduced,
          a.theme,a.glass_intensity,a.glacier_background,a.retro_background,a.illustration_mode,a.background_animation,
          a.motion_preference,a.sidebar_mode,a.sidebar_collapsed,a.version
        from users x left join user_preferences p on p.user_id=x.id left join user_appearance a on a.user_id=x.id
        where x.id=:u
        """,
        "u", u);
    var out = new LinkedHashMap<String, Object>();
    out.put("theme", or(r.get("theme"), "GLACIER"));
    out.put("appearance_mode", r.get("appearance_mode"));
    out.put("glass_intensity", or(r.get("glass_intensity"), "BALANCED"));
    var backgrounds = new LinkedHashMap<String, Object>();
    backgrounds.put("GLACIER", or(r.get("glacier_background"), "GLACIER_FLOW"));
    backgrounds.put("RETRO_ARCADE", or(r.get("retro_background"), "RETRO_CLASSIC"));
    out.put("backgrounds", backgrounds);
    out.put("illustration_mode", or(r.get("illustration_mode"), "FULL"));
    out.put("background_animation", or(r.get("background_animation"), "SYSTEM"));
    // Accounts from before 2.0 only have the reduced-motion switch.
    out.put("motion_preference", or(r.get("motion_preference"), Boolean.TRUE.equals(r.get("reduced")) ? "REDUCED" : "SYSTEM"));
    out.put("interface_density", r.get("density"));
    out.put("sidebar_mode", or(r.get("sidebar_mode"), "REMEMBER"));
    out.put("sidebar_collapsed", Boolean.TRUE.equals(r.get("sidebar_collapsed")));
    out.put("hide_balances_by_default", Boolean.TRUE.equals(r.get("hide")));
    out.put("version", r.get("version") == null ? 0 : r.get("version"));
    return out;
  }

  private static Object or(Object v, String fallback) {
    return v == null ? fallback : v;
  }

  private static String pick(Object v, Set<String> allowed, String what) {
    require(v instanceof String s && allowed.contains(s), "Choose a valid " + what);
    return (String) v;
  }

  private static boolean bool(Object v) {
    require(v instanceof Boolean, "Select true or false");
    return (Boolean) v;
  }
}
