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

  private final Map<String, Window> windows =
      Collections.synchronizedMap(
          new LinkedHashMap<>(256, .75f, true) {
            protected boolean removeEldestEntry(Map.Entry<String, Window> e) {
              return size() > 2048;
            }
          });

  protected boolean shouldNotFilter(HttpServletRequest r) {
    return !r.getRequestURI().equals("/oauth2/authorization/google");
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
    if (bucket.count > 30) {
      res.setHeader("Retry-After", "60");
      res.sendError(429);
      return;
    }
    chain.doFilter(req, res);
  }
}
