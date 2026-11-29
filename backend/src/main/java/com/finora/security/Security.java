package com.finora.security;

import com.finora.common.Db;
import jakarta.servlet.DispatcherType;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/**
 * Stateless API security: identity comes from HttpOnly JWT cookies (see {@link Tokens}); no
 * server session holds the login. CSRF protection uses an HttpOnly cookie-backed token that the
 * SPA obtains from {@code /api/v1/auth/csrf} and echoes in a header.
 */
@Configuration
public class Security {
  @Bean
  SecurityFilterChain chain(
      HttpSecurity http,
      Identity identity,
      Environment env,
      Db db,
      Tokens tokens,
      com.finora.telegram.AdminAlerts alerts,
      @Value("${finora.allowed-emails}") String emails,
      @Value("${finora.frontend-url}") String frontend,
      @Value("${server.servlet.session.cookie.secure:true}") boolean secure,
      ObjectProvider<ClientRegistrationRepository> registrations)
      throws Exception {
    boolean googleEnabled = registrations.getIfAvailable() != null;
    if (googleEnabled
        && Arrays.asList(env.getActiveProfiles()).contains("prod")
        && emails.isBlank())
      throw new IllegalStateException("GOOGLE_ALLOWED_EMAILS must be configured");
    if (googleEnabled) {
      var google = new OidcUserService();
      http.oauth2Login(
          o ->
              o.userInfoEndpoint(
                      i ->
                          i.oidcUserService(
                              req -> {
                                var u = google.loadUser(req);
                                identity.provision(u);
                                return u;
                              }))
                  .successHandler(
                      (req, res, a) -> {
                        // Google proves identity once; Finora then issues its own JWT cookies.
                        var user =
                            (UUID)
                                db.row(
                                        "select id from users where google_sub=:s",
                                        "s",
                                        ((OidcUser) a.getPrincipal()).getSubject())
                                    .get("id");
                        tokens.signIn(user, true, req, res);
                        alerts.signedIn(user, "Google");
                        var session = req.getSession(false);
                        if (session != null) session.invalidate();
                        res.sendRedirect(frontend + "/dashboard");
                      })
                  .failureHandler((req, res, e) -> res.sendRedirect(frontend + "/?auth=denied")));
    }
    var csrf = new CookieCsrfTokenRepository();
    csrf.setCookieName("FINORA_CSRF");
    csrf.setCookieCustomizer(c -> c.httpOnly(true).secure(secure).sameSite("Lax"));
    // Only the Telegram webhook and the internal scheduler skip CSRF; each checks its own secret.
    return http.csrf(
            c ->
                c.csrfTokenRepository(csrf)
                    .ignoringRequestMatchers(
                        "/api/v1/integrations/telegram/webhook",
                        "/api/v1/internal/telegram/notifications/process-due"))
        // Stateless: the login lives only in the JWT cookies (see JwtCookieFilter).
        .securityContext(c -> c.securityContextRepository(new RequestAttributeSecurityContextRepository()))
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .addFilterAfter(new JwtCookieFilter(tokens), SecurityContextHolderFilter.class)
        .addFilterBefore(new PasswordChangeGate(), AuthorizationFilter.class)
        .authorizeHttpRequests(
            a ->
                a.dispatcherTypeMatchers(DispatcherType.FORWARD, DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(
                        "/actuator/health",
                        "/api/v1/ping",
                        "/api/v1/auth/csrf",
                        "/api/v1/auth/options",
                        "/api/v1/auth/login",
                        "/api/v1/auth/register",
                        "/api/v1/auth/password-reset",
                        "/api/v1/auth/refresh",
                        "/api/v1/auth/logout",
                        "/api/v1/integrations/telegram/webhook",
                        "/api/v1/internal/telegram/notifications/process-due")
                    .permitAll()
                    .requestMatchers("/actuator/**")
                    .denyAll()
                    .requestMatchers(
                        "/api/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                    .authenticated()
                    .anyRequest()
                    .permitAll())
        .requestCache(c -> c.disable())
        .exceptionHandling(
            e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
        .logout(
            l ->
                l.logoutUrl("/api/v1/auth/logout")
                    .addLogoutHandler((q, r, a) -> tokens.signOut(q, r))
                    .invalidateHttpSession(true)
                    .logoutSuccessHandler((q, r, a) -> r.setStatus(204)))
        .headers(
            h ->
                h.contentSecurityPolicy(
                    c ->
                        c.policyDirectives(
                            "default-src 'self'; script-src 'self'; style-src 'self'"
                                + " 'unsafe-inline'; img-src 'self' data:"
                                + " https://lh3.googleusercontent.com; font-src 'self'; connect-src"
                                + " 'self'; frame-ancestors 'none'; base-uri 'self'; form-action"
                                + " 'self'")))
        .build();
  }
}
