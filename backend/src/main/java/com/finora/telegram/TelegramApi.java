package com.finora.telegram;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Minimal Telegram Bot API client. The token is part of every URL, so URLs and exception messages
 * are never logged; failures are reported as sanitised {@link TelegramException}s.
 */
@Component
public class TelegramApi {
  public static final int MAX_TEXT = 4096;
  private static final Logger log = LoggerFactory.getLogger(TelegramApi.class);
  private final TelegramProperties props;
  private final ObjectMapper json;
  private final RestClient http;

  public TelegramApi(TelegramProperties props, ObjectMapper json) {
    this.props = props;
    this.json = json;
    var factory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    factory.setReadTimeout(Duration.ofSeconds(40));
    this.http = RestClient.builder().requestFactory(factory).build();
  }

  /** A failed call. {@code permanent} means retrying cannot help (blocked bot, bad chat, auth). */
  public static class TelegramException extends RuntimeException {
    public final int code;
    public final boolean permanent;
    public final int retryAfter;

    public TelegramException(int code, String description, boolean permanent, int retryAfter) {
      super("Telegram API " + code + ": " + description, null, false, false);
      this.code = code;
      this.permanent = permanent;
      this.retryAfter = retryAfter;
    }

    public boolean blocked() {
      return code == 403;
    }
  }

  /** Calls a Bot API method and returns its {@code result}. */
  public JsonNode call(String method, Map<String, ?> body) {
    if (props.token.isBlank()) throw new TelegramException(0, "not configured", true, 0);
    JsonNode response;
    try {
      String raw =
          http.post()
              .uri("https://api.telegram.org/bot{token}/{method}", props.token, method)
              .contentType(MediaType.APPLICATION_JSON)
              .body(body == null ? Map.of() : body)
              .exchange((req, res) -> new String(res.getBody().readAllBytes()));
      response = json.readTree(raw);
    } catch (RuntimeException | java.io.IOException ex) {
      // Never include the exception message: it may contain the request URL with the token.
      log.warn("Telegram {} failed: {}", method, ex.getClass().getSimpleName());
      throw new TelegramException(0, "network error", false, 0);
    }
    if (response.path("ok").asBoolean(false)) return response.path("result");
    int code = response.path("error_code").asInt(0);
    String description = sanitize(response.path("description").asText(""));
    int retryAfter = response.path("parameters").path("retry_after").asInt(0);
    boolean permanent = code == 401 || code == 403 || code == 404 || (code == 400 && !description.contains("message is not modified"));
    if (code == 400 && description.contains("message is not modified"))
      return json.createObjectNode();
    throw new TelegramException(code, description, permanent, retryAfter);
  }

  /**
   * Downloads a file Telegram reported through getFile (profile photos). At most {@code maxBytes};
   * the URL (which contains the token) is never logged or returned.
   */
  public byte[] download(String filePath, int maxBytes) {
    if (props.token.isBlank()) throw new TelegramException(0, "not configured", true, 0);
    if (filePath == null || !filePath.matches("[A-Za-z0-9_./-]{1,200}") || filePath.contains(".."))
      throw new TelegramException(0, "invalid file path", true, 0);
    try {
      return http.get()
          .uri("https://api.telegram.org/file/bot{token}/{path}", props.token, filePath)
          .exchange((req, res) -> {
            if (!res.getStatusCode().is2xxSuccessful()) throw new java.io.IOException("status " + res.getStatusCode().value());
            byte[] body = res.getBody().readNBytes(maxBytes + 1);
            if (body.length > maxBytes) throw new java.io.IOException("too large");
            return body;
          });
    } catch (RuntimeException ex) {
      log.warn("Telegram file download failed: {}", ex.getClass().getSimpleName());
      throw new TelegramException(0, "download failed", false, 0);
    }
  }

  private static String sanitize(String s) {
    s = s.replaceAll("bot\\d+:[A-Za-z0-9_-]+", "bot<redacted>");
    return s.length() > 160 ? s.substring(0, 160) : s;
  }

  // --------------------------------------------------------------- helpers

  /** Escapes text for Telegram HTML parse mode. */
  public static String html(Object v) {
    return String.valueOf(v).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  /** Splits long text on line boundaries so each part fits Telegram's limit. */
  public static List<String> split(String text) {
    List<String> parts = new ArrayList<>();
    var current = new StringBuilder();
    for (String line : text.split("\n", -1)) {
      if (current.length() + line.length() + 1 > MAX_TEXT - 50 && current.length() > 0) {
        parts.add(current.toString());
        current.setLength(0);
      }
      if (current.length() > 0) current.append('\n');
      current.append(line.length() > MAX_TEXT - 50 ? line.substring(0, MAX_TEXT - 50) : line);
    }
    if (current.length() > 0) parts.add(current.toString());
    return parts;
  }

  public static Map<String, Object> button(String text, String data) {
    if (data.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 64)
      throw new IllegalArgumentException("callback_data too long");
    return Map.of("text", text, "callback_data", data);
  }

  public static Map<String, Object> link(String text, String url) {
    return Map.of("text", text, "url", url);
  }

  /** Inline keyboard from rows of buttons. */
  @SafeVarargs
  public static Map<String, Object> keyboard(List<Map<String, Object>>... rows) {
    return keyboard(List.of(rows));
  }

  /**
   * Telegram rejects the whole message when a URL button points to localhost or a private
   * address ("Wrong HTTP URL"), so such buttons are dropped (local development only).
   */
  public static Map<String, Object> keyboard(List<List<Map<String, Object>>> rows) {
    var kept = rows.stream()
        .map(r -> r.stream().filter(b -> !(b.get("url") instanceof String u) || publicUrl(u)).toList())
        .filter(r -> !r.isEmpty())
        .toList();
    return Map.of("inline_keyboard", kept);
  }

  static boolean publicUrl(String url) {
    try {
      String host = java.net.URI.create(url).getHost();
      if (host == null) return false;
      host = host.toLowerCase(java.util.Locale.ROOT);
      return !(host.equals("localhost") || host.endsWith(".local") || host.equals("0.0.0.0")
          || host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.")
          || host.matches("172\\.(1[6-9]|2\\d|3[01])\\..*") || host.startsWith("[") || !host.contains("."));
    } catch (IllegalArgumentException e) {
      return false;
    }
  }
}
