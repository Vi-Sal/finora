package com.finora.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Until a one-time password is replaced, a session may only reach the auth endpoints (profile,
 * CSRF token, password change, sign-out). Every financial endpoint answers 403.
 */
public class PasswordChangeGate extends OncePerRequestFilter {
  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    String path = req.getRequestURI();
    if (auth != null
        && auth.getPrincipal() instanceof FinoraPrincipal p
        && p.mustChangePassword()
        && (path.startsWith("/api/") || path.startsWith("/v3/api-docs"))
        && !path.startsWith("/api/v1/auth/")) {
      res.setStatus(HttpServletResponse.SC_FORBIDDEN);
      res.setContentType("application/problem+json");
      res.getWriter()
          .write(
              "{\"status\":403,\"code\":\"PASSWORD_CHANGE_REQUIRED\","
                  + "\"detail\":\"Choose a new password to continue.\"}");
      return;
    }
    chain.doFilter(req, res);
  }
}
