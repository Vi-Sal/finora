package com.finora;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finora.security.Identity;
import com.finora.security.Passwords;
import com.finora.security.Tokens;
import com.finora.telegram.TelegramApi;
import com.finora.telegram.TelegramIdentity;
import com.finora.telegram.TelegramProperties;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Loopback-only test process with its own disposable database. Excluded from bootJar. Telegram is
 * simulated: outgoing Bot API calls are captured, and /__fixture/telegram/* plays the user's side of
 * the bot (open the deep link, press Confirm) so the browser tests can register end to end.
 */
public class BrowserFixture {
  public static void main(String[] args) {
    var pg = new PostgreSQLContainer<>("postgres:16-alpine");
    pg.start();
    Runtime.getRuntime().addShutdownHook(new Thread(pg::stop));
    SpringApplication.run(
        new Class<?>[] {Finora.class, FixtureIdentity.class},
        new String[] {
          "--spring.datasource.url=" + pg.getJdbcUrl(),
          "--spring.datasource.username=" + pg.getUsername(),
          "--spring.datasource.password=" + pg.getPassword(),
          "--server.port=18080",
          "--server.address=127.0.0.1",
          "--spring.profiles.active=local",
          "--server.servlet.session.cookie.secure=false",
          "--AUTH_BREACHED_PASSWORD_CHECK=false",
          "--AUTH_OTP_RESEND_COOLDOWN_SECONDS=0",
          "--AUTH_OTP_MAX_SENDS_PER_HOUR=100",
          "--KEEP_AWAKE_ENABLED=false"
        });
  }

  /** Records Bot API calls instead of sending them; remembers the last verification code. */
  static class CapturingTelegram extends TelegramApi {
    final AtomicReference<String> lastCode = new AtomicReference<>("");
    final ObjectMapper json;

    CapturingTelegram(TelegramProperties props, ObjectMapper json) {
      super(props, json);
      this.json = json;
    }

    @Override
    @SuppressWarnings("unchecked")
    public JsonNode call(String method, Map<String, ?> body) {
      if (body != null && body.get("reply_markup") instanceof Map<?, ?> markup
          && markup.get("inline_keyboard") instanceof List<?> rows)
        for (Object row : rows)
          for (Object button : (List<Object>) row)
            if (button instanceof Map<?, ?> b && b.get("copy_text") instanceof Map<?, ?> copy)
              lastCode.set(String.valueOf(copy.get("text")));
      return json.createObjectNode().put("message_id", 1);
    }
  }

  @TestConfiguration
  static class FixtureIdentity {
    static final AtomicLong telegramIds = new AtomicLong(5_000_000_000L);

    @Bean
    @Primary
    CapturingTelegram capturingTelegram(TelegramProperties props, ObjectMapper json) {
      return new CapturingTelegram(props, json);
    }

    @Bean
    RouterFunction<ServerResponse> testSession(
        Identity identity, com.finora.common.Db db, Tokens tokens, Passwords passwords,
        TelegramIdentity telegram, CapturingTelegram api, ObjectMapper json,
        com.finora.admin.AdminProvisioning provisioning) {
      return RouterFunctions.route()
          // A fresh native account, signed in.
          .GET(
              "/__fixture/login",
              req -> {
                String name = "browser_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
                UUID id =
                    db.insert(
                        "insert into users(username,normalized_username,full_name,password_hash) values(:n,:n,'Finora Tester',:h) returning id",
                        "n", name, "h", passwords.hash("Glacier-Fixture-2026"));
                identity.seedDefaults(id);
                var proxy = new org.springframework.mock.web.MockHttpServletResponse();
                tokens.signIn(id, true, req.servletRequest(), proxy);
                var redirect = ServerResponse.temporaryRedirect(java.net.URI.create("/onboarding"));
                proxy.getHeaders("Set-Cookie").forEach(c -> redirect.header("Set-Cookie", c));
                return redirect.build();
              })
          // Plays the Telegram user: opens the deep link (?start=…) as @username and confirms.
          .GET(
              "/__fixture/telegram/connect",
              req -> {
                String link = req.param("link").orElseThrow();
                String username = req.param("username").orElseThrow();
                long tg = telegramIds.incrementAndGet();
                String start = "/start " + link.substring(link.indexOf("start=") + 6);
                var from = json.createObjectNode().put("id", tg).put("is_bot", false).put("first_name", "Dara")
                    .put("username", username).put("language_code", "en");
                var message = json.createObjectNode().put("text", start);
                message.set("from", from);
                message.putObject("chat").put("id", tg).put("type", "private");
                var update = json.createObjectNode();
                update.set("message", message);
                telegram.handle(update, message, from, tg, "en", start, null);
                String code = (String) db.row(
                        "select code from auth_registrations where telegram_user_id=:t order by created_at desc limit 1", "t", tg)
                    .get("code");
                var callback = json.createObjectNode();
                callback.put("data", "ra:y:" + code).put("id", "cb" + tg);
                callback.set("from", from);
                callback.set("message", message);
                var press = json.createObjectNode();
                press.set("callback_query", callback);
                telegram.handle(press, message, from, tg, "en", null, "cb" + tg);
                return ServerResponse.ok().body(Map.of("telegram_user_id", tg));
              })
          // The single administrator (created and provisioned once), with a verified Telegram link.
          .GET(
              "/__fixture/admin",
              req -> {
                var existing = db.rows("select u.username from users u join user_roles r on r.user_id=u.id where r.role_id=2");
                if (existing.isEmpty()) {
                  UUID id = db.insert(
                      "insert into users(username,normalized_username,full_name,password_hash) values('finora_admin','finora_admin','Finora Administrator',:h) returning id",
                      "h", passwords.hash("Glacier-Admin-2026"));
                  identity.seedDefaults(id);
                  long tg = telegramIds.incrementAndGet();
                  UUID a = db.insert(
                      "insert into telegram_accounts(user_id,telegram_user_id,telegram_chat_id,telegram_username,first_name,verified_at) values(:u,:t,:t,'finora_admin','Admin',now()) returning id",
                      "u", id, "t", tg);
                  db.run("insert into telegram_preferences(telegram_account_id) values(:a)", "a", a);
                  provisioning.provision(id);
                }
                return ServerResponse.ok().body(Map.of("username", "finora_admin", "password", "Glacier-Admin-2026"));
              })
          // The last verification code the bot "sent" (fixture only).
          .GET("/__fixture/telegram/code", req -> ServerResponse.ok().body(Map.of("code", api.lastCode.get())))
          .build();
    }
  }
}
