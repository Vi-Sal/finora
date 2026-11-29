package com.finora.telegram;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/**
 * Public Telegram webhook and the protected scheduler hook. Neither uses the browser session or
 * CSRF; each has its own secret, compared in constant time.
 */
@RestController
public class TelegramWebhook {
  static final int MAX_BODY = 1024 * 1024;
  private final TelegramProperties props;
  private final TelegramInbox inbox;
  private final TelegramNotifier notifier;
  private final ObjectMapper json;

  public TelegramWebhook(TelegramProperties props, TelegramInbox inbox, TelegramNotifier notifier, ObjectMapper json) {
    this.props = props;
    this.inbox = inbox;
    this.notifier = notifier;
    this.json = json;
  }

  static boolean matches(String expected, String presented) {
    if (expected == null || expected.isBlank() || presented == null) return false;
    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8), presented.getBytes(StandardCharsets.UTF_8));
  }

  @PostMapping("/api/v1/integrations/telegram/webhook")
  public ResponseEntity<Void> receive(
      @RequestHeader(value = "X-Telegram-Bot-Api-Secret-Token", required = false) String secret,
      HttpServletRequest request)
      throws IOException {
    if (!props.ready()) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    if (!matches(props.webhookSecret, secret)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    if (request.getContentLengthLong() > MAX_BODY) return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
    byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
    if (body.length > MAX_BODY) return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
    JsonNode update;
    try {
      update = json.readTree(body);
    } catch (IOException ex) {
      return ResponseEntity.badRequest().build();
    }
    if (update == null || !update.isObject() || !update.path("update_id").canConvertToLong())
      return ResponseEntity.badRequest().build();
    // Stored durably before acknowledging; a redelivery is acknowledged without reprocessing.
    inbox.accept(update);
    return ResponseEntity.ok().build();
  }

  @PostMapping("/api/v1/internal/telegram/notifications/process-due")
  public ResponseEntity<Map<String, Object>> processDue(
      @RequestHeader(value = "X-Finora-Scheduler-Secret", required = false) String secret) {
    if (props.schedulerSecret.length() < 16 || !matches(props.schedulerSecret, secret))
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    if (!props.ready()) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    return ResponseEntity.ok(Map.of("queued", notifier.processDue()));
  }
}
