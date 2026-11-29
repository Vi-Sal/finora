package com.finora.security;

import com.finora.common.Db;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * Database-driven navigation (Finora 1.8): menus assigned to the role through role_menus, active,
 * visible and allowed by the role's permissions, ordered, with nested children. Only internal paths
 * exist (a check constraint requires a leading "/").
 */
@Service
public class Menus {
  private final Db db;

  public Menus(Db db) {
    this.db = db;
  }

  public List<Map<String, Object>> forRole(String role) {
    if (role == null) return List.of();
    var rows = db.rows(
        """
        select m.id,m.code,m.label,m.label_key,m.icon,m.path,m.group_code,m.display_order,m.parent_id
        from menus m join role_menus rm on rm.menu_id=m.id join roles r on r.id=rm.role_id
        where r.code=:role and r.status='ACTIVE' and m.status='ACTIVE' and m.visible
          and (m.required_permission is null or exists (
            select 1 from role_permissions rp join permissions p on p.id=rp.permission_id
            where rp.role_id=r.id and p.code=m.required_permission and p.status='ACTIVE'))
        order by m.display_order, m.id
        """,
        "role", role);
    var byId = new LinkedHashMap<Object, Map<String, Object>>();
    for (var r : rows) {
      var m = new LinkedHashMap<String, Object>();
      m.put("code", r.get("code"));
      m.put("label", r.get("label"));
      m.put("label_key", r.get("label_key"));
      m.put("icon", r.get("icon"));
      m.put("path", r.get("path"));
      m.put("group", r.get("group_code"));
      m.put("order", r.get("display_order"));
      m.put("children", new ArrayList<Map<String, Object>>());
      m.put("_parent", r.get("parent_id"));
      byId.put(r.get("id"), m);
    }
    var top = new ArrayList<Map<String, Object>>();
    for (var m : byId.values()) {
      Object parent = m.remove("_parent");
      if (parent != null && byId.containsKey(parent)) {
        @SuppressWarnings("unchecked")
        var children = (List<Map<String, Object>>) byId.get(parent).get("children");
        children.add(m);
      } else top.add(m);
    }
    return top;
  }

  public static String defaultRoute(String role) {
    return FinoraPrincipal.ADMIN.equals(role) ? "/admin/dashboard" : "/dashboard";
  }
}
