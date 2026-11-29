package com.finora.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** HttpOnly, SameSite=Strict cookies that bind multi-step auth flows to one browser. */
@Component
public class AuthCookies {
  public static final String REGISTRATION = "FINORA_REG";
  public static final String RESET = "FINORA_RESET";
  public static final String RESET_AUTH = "FINORA_RESET_AUTH";
  private final boolean secure;

  public AuthCookies(@Value("${server.servlet.session.cookie.secure:true}") boolean secure) {
    this.secure = secure;
  }

  public void set(HttpServletResponse res, String name, String value, Duration life) {
    res.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from(name, value)
            .httpOnly(true)
            .secure(secure)
            .sameSite("Strict")
            .path("/api/v1/auth")
            .maxAge(life)
            .build()
            .toString());
  }

  public void clear(HttpServletResponse res, String name) {
    set(res, name, "", Duration.ZERO);
  }

  public static String read(HttpServletRequest req, String name) {
    if (req.getCookies() == null) return null;
    for (Cookie c : req.getCookies()) if (c.getName().equals(name) && !c.getValue().isBlank()) return c.getValue();
    return null;
  }
}
