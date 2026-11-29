package com.finora.security;

import java.io.Serializable;
import java.util.UUID;
import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * The authenticated user for a request, built from a verified access JWT and a live device
 * session row. {@code mustChangePassword} restricts the request to the auth endpoints.
 */
public record FinoraPrincipal(
    UUID id, String username, boolean mustChangePassword, UUID sessionId)
    implements AuthenticatedPrincipal, Serializable {
  @Override
  public String getName() {
    return username;
  }
}
