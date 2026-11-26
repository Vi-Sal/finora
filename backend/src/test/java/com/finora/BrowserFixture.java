package com.finora;

import com.finora.security.Identity;
import jakarta.servlet.http.*;
import java.time.Instant;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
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
          "--finora.allowed-emails=browser@example.invalid"
        });
  }

  @TestConfiguration
  static class FixtureIdentity {
    @Bean
    RouterFunction<ServerResponse> testSession(Identity identity) {
      return RouterFunctions.route()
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
                var ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(
                    new OAuth2AuthenticationToken(u, u.getAuthorities(), "google"));
                req.servletRequest()
                    .getSession()
                    .setAttribute(
                        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, ctx);
                return ServerResponse.temporaryRedirect(java.net.URI.create("/onboarding")).build();
              })
          .build();
    }
  }
}
