package com.finora.config;

import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.*;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class Web {
  @Bean
  Jackson2ObjectMapperBuilderCustomizer decimals() {
    return builder -> builder.serializerByType(BigDecimal.class, ToStringSerializer.instance);
  }

  @Bean
  OncePerRequestFilter correlation() {
    return new OncePerRequestFilter() {
      protected void doFilterInternal(
          HttpServletRequest req, HttpServletResponse res, FilterChain chain)
          throws IOException, ServletException {
        String id = UUID.randomUUID().toString();
        res.setHeader("X-Request-ID", id);
        // Profile photos are versioned (?v=) and set their own private cache (Finora 1.10).
        boolean avatar = req.getRequestURI().endsWith("/avatar") && "GET".equals(req.getMethod());
        if ((req.getRequestURI().startsWith("/api/") && !avatar) || req.getRequestURI().equals("/index.html"))
          res.setHeader("Cache-Control", "no-store");
        try (var ignored = MDC.putCloseable("requestId", id)) {
          chain.doFilter(req, res);
        }
      }
    };
  }

  @Controller
  public static class Spa {
    @GetMapping({
      "/",
      "/dashboard",
      "/transactions",
      "/wallets",
      "/budgets",
      "/savings",
      "/recurring",
      "/calendar",
      "/analytics",
      "/financial-health",
      "/settings",
      "/settings/appearance",
      "/onboarding",
      "/demo",
      // Administrator console (the page itself is public; every admin API is ADMIN-only).
      "/admin",
      "/admin/dashboard",
      "/admin/users",
      "/admin/users/{userId}",
      "/admin/analytics",
      "/admin/financial-health",
      "/admin/categories",
      "/admin/audit-logs",
      "/admin/telegram",
      "/admin/system",
      "/admin/settings",
      "/admin/settings/appearance",
      "/admin/security"
    })
    public String index() {
      return "forward:/index.html";
    }
  }
}
