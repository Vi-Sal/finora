package com.finora.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.*;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.*;

/**
 * Google sign-in is optional. It is enabled only when GOOGLE_CLIENT_ID is set, so the app starts
 * with username/password accounts alone.
 */
@Configuration
@ConditionalOnExpression("!'${GOOGLE_CLIENT_ID:}'.isBlank()")
public class GoogleLogin {
  @Bean
  ClientRegistrationRepository googleRegistrations(
      @Value("${GOOGLE_CLIENT_ID}") String id,
      @Value("${GOOGLE_CLIENT_SECRET:}") String secret,
      @Value("${APP_BASE_URL:http://localhost:8080}") String base) {
    return new InMemoryClientRegistrationRepository(
        CommonOAuth2Provider.GOOGLE
            .getBuilder("google")
            .clientId(id)
            .clientSecret(secret)
            .redirectUri(base.replaceAll("/+$", "") + "/login/oauth2/code/google")
            .scope("openid", "profile", "email")
            .build());
  }
}
