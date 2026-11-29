package com.finora.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/**
 * Keeps the Render free instance awake. Render stops a free web service after 15 minutes without
 * inbound traffic; this calls the service's own public URL ({@code RENDER_EXTERNAL_URL}, set by
 * Render automatically, or {@code KEEP_AWAKE_URL}) at {@code /api/v1/ping} every minute, which
 * travels through Render's proxy and counts as traffic. Off when no URL is configured (local
 * development) or with {@code KEEP_AWAKE_ENABLED=false}.
 *
 * <p>{@code GET /api/v1/ping} is public, touches no database and reveals nothing beyond "up".
 */
@RestController
public class KeepAwake {
  private static final Logger log = LoggerFactory.getLogger(KeepAwake.class);
  public static final String PATH = "/api/v1/ping";

  private final URI target;
  private final RestClient http;
  private int failures;

  public KeepAwake(
      @Value("${KEEP_AWAKE_ENABLED:true}") boolean enabled,
      @Value("${KEEP_AWAKE_URL:${RENDER_EXTERNAL_URL:}}") String baseUrl) {
    String base = baseUrl.strip().replaceAll("/+$", "");
    this.target =
        enabled && base.matches("https?://[^\\s/]+(/.*)?") ? URI.create(base + PATH) : null;
    var factory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    factory.setReadTimeout(Duration.ofSeconds(20));
    this.http = RestClient.builder().requestFactory(factory).build();
    if (target != null) log.info("Keep-awake ping enabled every minute: {}", target);
    else log.info("Keep-awake ping disabled (no RENDER_EXTERNAL_URL / KEEP_AWAKE_URL)");
  }

  @GetMapping(PATH)
  public ResponseEntity<Map<String, Object>> ping() {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(Map.of("status", "ok", "time", Instant.now().toString()));
  }

  @Scheduled(
      fixedDelayString = "${KEEP_AWAKE_INTERVAL_MS:60000}",
      initialDelayString = "${KEEP_AWAKE_INITIAL_DELAY_MS:60000}")
  public void tick() {
    if (target == null) return;
    try {
      http.get().uri(target).header("User-Agent", "Finora-KeepAwake").retrieve().toBodilessEntity();
      com.finora.common.JobStatus.ok("keep-awake");
      if (failures > 0) log.info("Keep-awake ping recovered after {} failed attempt(s)", failures);
      failures = 0;
    } catch (RuntimeException e) {
      // Logged once per outage, not every minute.
      com.finora.common.JobStatus.fail("keep-awake", e);
      if (failures++ == 0)
        log.warn("Keep-awake ping failed: {}", e.getClass().getSimpleName());
    }
  }

  /** The URL being pinged, or null when disabled (tests and diagnostics). */
  public URI target() {
    return target;
  }
}
