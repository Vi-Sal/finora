package com.finora.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates a request from the HttpOnly access-token cookie. An invalid, expired or revoked
 * token simply leaves the request anonymous, so protected endpoints answer 401 and the browser
 * calls {@code /api/v1/auth/refresh}.
 */
public class JwtCookieFilter extends OncePerRequestFilter {
  private final Tokens tokens;
  // Request-scoped only: nothing about the login is kept in a server session.
  private final RequestAttributeSecurityContextRepository contexts =
      new RequestAttributeSecurityContextRepository();

  public JwtCookieFilter(Tokens tokens) {
    this.tokens = tokens;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    var existing = SecurityContextHolder.getContext().getAuthentication();
    if (existing == null || !existing.isAuthenticated() || existing.getPrincipal() instanceof String)
      tokens
          .authenticate(req)
          .ifPresent(
              p -> {
                var ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(p, null, p.authorities()));
                SecurityContextHolder.setContext(ctx);
                // Marks the request as already authenticated so the session-management filter
                // does not treat it as a new login (which would rotate the CSRF cookie).
                contexts.saveContext(ctx, req, res);
              });
    chain.doFilter(req, res);
  }
}
