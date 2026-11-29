package com.finora.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Marks a real HTTP request so {@link Db} may remember lookups (account, timezone "today",
 * exchange rate) for that request only. Without the mark (scheduler, Telegram workers, tests
 * calling services directly) every lookup goes to the database.
 */
@Component
public class RequestMemo extends OncePerRequestFilter {
  public static final String ENABLED = "finora.memo";

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    req.setAttribute(ENABLED, Boolean.TRUE);
    try {
      chain.doFilter(req, res);
    } finally {
      req.removeAttribute(ENABLED);
    }
  }
}
