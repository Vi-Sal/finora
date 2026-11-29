package com.finora.telegram;

import com.finora.common.Origin;
import com.finora.security.FinoraPrincipal;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Runs work as the linked Finora user, so every existing service, ownership check and
 * {@code Db.user()} call applies to Telegram exactly as it does to the web. Records created inside
 * are tagged with source TELEGRAM.
 */
@Component
public class TelegramActor {
  public <T> T as(UUID user, Supplier<T> work) {
    var previous = SecurityContextHolder.getContext();
    var ctx = SecurityContextHolder.createEmptyContext();
    ctx.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            new FinoraPrincipal(user, "telegram", false, null), null, List.of()));
    SecurityContextHolder.setContext(ctx);
    try {
      return Origin.as("TELEGRAM", work);
    } finally {
      SecurityContextHolder.setContext(previous);
    }
  }

  public void run(UUID user, Runnable work) {
    as(
        user,
        () -> {
          work.run();
          return null;
        });
  }
}
