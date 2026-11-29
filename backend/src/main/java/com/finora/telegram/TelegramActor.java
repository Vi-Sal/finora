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
  private final com.finora.common.Db db;

  public TelegramActor(com.finora.common.Db db) {
    this.db = db;
  }

  public <T> T as(UUID user, Supplier<T> work) {
    // Only an ACTIVE personal (USER) account may act through the bot.
    if (db.rows(
            "select 1 from users u join user_roles ur on ur.user_id=u.id where u.id=:u and u.status='ACTIVE' and ur.role_id=1",
            "u", user)
        .isEmpty())
      throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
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
