package com.finora.security;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * The authenticated user for a request, built from a verified access JWT and a live device session
 * row. {@code role} and {@code permissions} come from the database on every request (RBAC,
 * Finora 1.8), so role or status changes apply immediately. A missing role yields no authorities:
 * protected access is denied rather than granted. {@code mustChangePassword} restricts the request
 * to the auth endpoints.
 */
public record FinoraPrincipal(
    UUID id, String username, boolean mustChangePassword, UUID sessionId, String role, Set<String> permissions)
    implements AuthenticatedPrincipal, Serializable {

  public static final String USER = "USER";
  public static final String ADMIN = "ADMIN";

  /** A USER principal without a session (Telegram worker, tests). */
  public FinoraPrincipal(UUID id, String username, boolean mustChangePassword, UUID sessionId) {
    this(id, username, mustChangePassword, sessionId, USER, Set.of());
  }

  public boolean admin() {
    return ADMIN.equals(role);
  }

  /** ROLE_&lt;role&gt; plus one authority per permission code. */
  public List<GrantedAuthority> authorities() {
    var out = new ArrayList<GrantedAuthority>();
    if (role != null) out.add(new SimpleGrantedAuthority("ROLE_" + role));
    if (permissions != null) permissions.forEach(p -> out.add(new SimpleGrantedAuthority(p)));
    return out;
  }

  @Override
  public String getName() {
    return username;
  }
}
