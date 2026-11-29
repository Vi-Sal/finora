package com.finora.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finora.common.Db;
import com.finora.common.FinanceChanged;
import com.finora.security.FinoraPrincipal;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Real-time refresh for the web app. A signed-in page opens {@code /api/v1/live}; the handshake
 * is authenticated by the same HttpOnly JWT cookie as every API call (the security filter chain
 * runs first) and only same-origin pages may connect. When a user's financial data changes — from
 * the web, Telegram or the recurring scheduler — every open page of that user receives
 * {@code {"type":"changed","action":...,"source":...}} after the change commits and refetches.
 * The socket only carries "something changed" signals: no financial data travels over it, and the
 * client never sends anything the server acts on.
 */
@Configuration
@EnableWebSocket
public class LiveUpdates extends TextWebSocketHandler implements WebSocketConfigurer, HandshakeInterceptor {
  private static final Logger log = LoggerFactory.getLogger(LiveUpdates.class);
  public static final String PATH = "/api/v1/live";
  /** Closed by the server because the sign-in ended; the client refreshes before reconnecting. */
  public static final CloseStatus SIGNED_OUT = new CloseStatus(4401, "Signed out");
  private static final int MAX_SOCKETS_PER_USER = 8;

  private final Db db;
  private final ObjectMapper json;
  private final String frontend;
  private final Map<UUID, Set<WebSocketSession>> sockets = new ConcurrentHashMap<>();

  public LiveUpdates(Db db, ObjectMapper json, @Value("${finora.frontend-url:}") String frontend) {
    this.db = db;
    this.json = json;
    this.frontend = frontend.replaceAll("/+$", "");
  }

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    var h = registry.addHandler(this, PATH).addInterceptors(this);
    // Default is same-origin only (cookies are sent cross-site, so origins must be checked).
    if (!frontend.isBlank()) h.setAllowedOrigins(frontend);
  }

  // ------------------------------------------------------------------ handshake

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest req, ServerHttpResponse res, WebSocketHandler h, Map<String, Object> attrs) {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !(auth.getPrincipal() instanceof FinoraPrincipal p) || p.sessionId() == null) {
      res.setStatusCode(HttpStatus.UNAUTHORIZED);
      return false;
    }
    attrs.put("user", p.id());
    attrs.put("sid", p.sessionId());
    return true;
  }

  @Override
  public void afterHandshake(ServerHttpRequest r, ServerHttpResponse s, WebSocketHandler h, Exception e) {}

  @Override
  public void afterConnectionEstablished(WebSocketSession raw) throws IOException {
    UUID user = (UUID) raw.getAttributes().get("user");
    var socket = new ConcurrentWebSocketSessionDecorator(raw, 5_000, 64 * 1024);
    var mine = sockets.computeIfAbsent(user, k -> ConcurrentHashMap.newKeySet());
    if (mine.size() >= MAX_SOCKETS_PER_USER) {
      raw.close(CloseStatus.POLICY_VIOLATION.withReason("Too many open pages"));
      return;
    }
    mine.add(socket);
    socket.sendMessage(new TextMessage("{\"type\":\"ready\"}"));
  }

  @Override
  protected void handleTextMessage(WebSocketSession s, TextMessage m) {
    // Clients only listen; "ping" keeps proxies (Render) from closing an idle connection.
  }

  @Override
  public void afterConnectionClosed(WebSocketSession raw, CloseStatus status) {
    remove(raw);
  }

  @Override
  public void handleTransportError(WebSocketSession raw, Throwable e) {
    remove(raw);
  }

  private void remove(WebSocketSession raw) {
    UUID user = (UUID) raw.getAttributes().get("user");
    if (user == null) return;
    var mine = sockets.get(user);
    if (mine == null) return;
    mine.removeIf(s -> s.getId().equals(raw.getId()));
    if (mine.isEmpty()) sockets.remove(user, mine);
  }

  // ------------------------------------------------------------------ push

  /** Runs after the change commits (or at once when there was no transaction). */
  @TransactionalEventListener(fallbackExecution = true)
  public void onChange(FinanceChanged e) {
    var mine = sockets.get(e.user());
    if (mine == null || mine.isEmpty()) return;
    String text;
    try {
      var body = new LinkedHashMap<String, Object>();
      body.put("type", "changed");
      body.put("action", e.action());
      body.put("source", e.source());
      text = json.writeValueAsString(body);
    } catch (Exception ex) {
      return;
    }
    for (var s : mine) {
      try {
        if (s.isOpen()) s.sendMessage(new TextMessage(text));
      } catch (Exception ex) {
        // A slow or broken page must never affect the change itself; the page refetches on reconnect.
        close(s, CloseStatus.SESSION_NOT_RELIABLE);
      }
    }
  }

  /** Every 30 s: close sockets whose sign-in was revoked (signed out, another device, expiry). */
  @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
  public void dropRevoked() {
    var open = sockets.values().stream().flatMap(Set::stream).toList();
    if (open.isEmpty()) return;
    var sids = open.stream().map(s -> (UUID) s.getAttributes().get("sid")).distinct().toList();
    var active = new HashSet<>(
        db.jdbc.sql("select id from auth_sessions where id in (:ids) and revoked_at is null and expires_at > now()")
            .param("ids", sids)
            .query(UUID.class)
            .list());
    for (var s : open) if (!active.contains((UUID) s.getAttributes().get("sid"))) close(s, SIGNED_OUT);
  }

  /** Open sockets of a user (tests and diagnostics). */
  public int open(UUID user) {
    var mine = sockets.get(user);
    return mine == null ? 0 : (int) mine.stream().filter(WebSocketSession::isOpen).count();
  }

  private void close(WebSocketSession s, CloseStatus status) {
    try {
      s.close(status);
    } catch (IOException e) {
      log.debug("Live socket close failed");
    }
    remove(s);
  }
}
