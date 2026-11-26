package com.finora.security;

import jakarta.servlet.DispatcherType;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration
public class Security {
  @Bean
  SecurityFilterChain chain(
      HttpSecurity http,
      Identity identity,
      Environment env,
      @Value("${finora.allowed-emails}") String emails,
      @Value("${finora.frontend-url}") String frontend)
      throws Exception {
    if (Arrays.asList(env.getActiveProfiles()).contains("prod") && emails.isBlank())
      throw new IllegalStateException("GOOGLE_ALLOWED_EMAILS must be configured");
    var google = new OidcUserService();
    return http.authorizeHttpRequests(
            a ->
                a.dispatcherTypeMatchers(DispatcherType.FORWARD, DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers("/actuator/health", "/api/v1/auth/csrf")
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
        .oauth2Login(
            o ->
                o.userInfoEndpoint(
                        i ->
                            i.oidcUserService(
                                req -> {
                                  var u = google.loadUser(req);
                                  identity.provision(u);
                                  return u;
                                }))
                    .successHandler((req, res, a) -> res.sendRedirect(frontend + "/dashboard"))
                    .failureHandler((req, res, e) -> res.sendRedirect(frontend + "/?auth=denied")))
        .logout(
            l ->
                l.logoutUrl("/api/v1/auth/logout")
                    .invalidateHttpSession(true)
                    .deleteCookies("FINORA_SESSION")
                    .logoutSuccessHandler((q, r, a) -> r.setStatus(204)))
        .sessionManagement(s -> s.sessionFixation(f -> f.changeSessionId()))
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
