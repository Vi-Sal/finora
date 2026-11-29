package com.finora.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(-110)
public class LoginThrottle extends OncePerRequestFilter {
  private record Window(long start, int count) {}

  private final int limit;

  public LoginThrottle(
      @org.springframework.beans.factory.annotation.Value(
              "${finora.auth-requests-per-minute:30}")
          int limit) {
    this.limit = limit;
  }

  private final Map<String, Window> windows =
      Collections.synchronizedMap(
          new LinkedHashMap<>(256, .75f, true) {
            protected boolean removeEldestEntry(Map.Entry<String, Window> e) {
              return size() > 2048;
            }
          });

  protected boolean shouldNotFilter(HttpServletRequest r) {
    String path = r.getRequestURI();
    return !(r.getMethod().equals("POST")
        && (path.equals("/api/v1/auth/login")
            || path.startsWith("/api/v1/auth/register/")
            || path.equals("/api/v1/auth/forgot-password")
            || path.startsWith("/api/v1/auth/reset-password/")
            || path.equals("/api/v1/auth/recovery-codes/redeem")
            || path.equals("/api/v1/auth/refresh")));
  }

  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    long now = System.currentTimeMillis();
    var bucket =
        windows.compute(
            req.getRemoteAddr(),
            (addr, w) ->
                w == null || now - w.start >= 60000
                    ? new Window(now, 1)
                    : new Window(w.start, w.count + 1));
    if (bucket.count > limit) {
      res.setHeader("Retry-After", "60");
      res.sendError(429);
      return;
    }
    chain.doFilter(req, res);
  }
}
