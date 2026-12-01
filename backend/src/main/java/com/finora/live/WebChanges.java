package com.finora.live;

import com.finora.common.FinanceChanged;
import com.finora.security.FinoraPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Signals other open pages of the same user after any successful web change that is not a ledger
 * posting (wallets, goals, budgets, recurring rules, settings). Ledger postings signal themselves
 * through {@code Db.audit}, whatever their origin.
 */
@Configuration
public class WebChanges implements WebMvcConfigurer, HandlerInterceptor {
  private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");
  private final ApplicationEventPublisher events;

  public WebChanges(ApplicationEventPublisher events) {
    this.events = events;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry
        .addInterceptor(this)
        .addPathPatterns("/api/v1/**")
        .excludePathPatterns("/api/v1/auth/**", "/api/v1/integrations/telegram/webhook", "/api/v1/internal/**",
            "/api/v1/financial-health/simulate", "/api/v1/financial-health/recalculate");
  }

  @Override
  public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
    if (ex != null || res.getStatus() >= 400 || !WRITES.contains(req.getMethod())) return;
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof FinoraPrincipal p)
      events.publishEvent(new FinanceChanged(p.id(), "WEB_UPDATE", "WEB", null));
  }
}
