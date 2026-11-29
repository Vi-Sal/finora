package com.finora;

import com.finora.security.Identity;
import com.finora.security.Tokens;
import jakarta.servlet.http.*;
import java.time.Instant;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.web.servlet.function.*;
import org.testcontainers.containers.PostgreSQLContainer;

/** Loopback-only test process with its own disposable database. Excluded from bootJar. */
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
          "--spring.security.oauth2.client.registration.google.client-id=browser-fixture",
          "--spring.security.oauth2.client.registration.google.client-secret=fixture-only",
          "--finora.allowed-emails=browser@example.invalid",
          "--spring.mail.username=fixture@finora.invalid"
        });
  }

  @TestConfiguration
  static class FixtureIdentity {
    @Bean
    CapturingMail fixtureMail() {
      return new CapturingMail();
    }

    @Bean
    RouterFunction<ServerResponse> testSession(
        Identity identity, CapturingMail mail, com.finora.common.Db db, Tokens tokens) {
      return RouterFunctions.route()
          .GET(
              "/__fixture/mail",
              req ->
                  ServerResponse.ok()
                      .body(
                          Map.of(
                              "count",
                              mail.sent.size(),
                              "one_time_password",
                              Objects.toString(mail.lastOneTimePassword(), ""))))
          .GET(
              "/__fixture/login",
              req -> {
                Instant now = Instant.now();
                var u =
                    new DefaultOidcUser(
                        List.of(),
                        new OidcIdToken(
                            "fixture",
                            now,
                            now.plusSeconds(3600),
                            Map.of(
                                "sub",
                                UUID.randomUUID().toString(),
                                "email_verified",
                                true,
                                "email",
                                "browser@example.invalid",
                                "name",
                                "Finora Tester")));
                identity.provision(u);
                UUID id =
                    (UUID)
                        db.row("select id from users where google_sub=:s", "s", u.getSubject())
                            .get("id");
                var proxy =
                    new org.springframework.mock.web.MockHttpServletResponse();
                tokens.signIn(id, true, req.servletRequest(), proxy);
                var redirect =
                    ServerResponse.temporaryRedirect(java.net.URI.create("/onboarding"));
                proxy.getHeaders("Set-Cookie").forEach(c -> redirect.header("Set-Cookie", c));
                return redirect.build();

              })
          .build();
    }
  }
}
