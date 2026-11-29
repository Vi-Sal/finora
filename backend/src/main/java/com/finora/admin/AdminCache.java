package com.finora.admin;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Short-lived cache for platform-wide aggregates only (never per-user responses or authorization).
 * Cleared on account status changes; each cached value carries its computation time.
 */
@Component
public class AdminCache {
  private record Entry(Object value, Instant at) {}

  private final Map<String, Entry> entries = new ConcurrentHashMap<>();
  private final long ttlMs;

  public AdminCache(@Value("${FINORA_ADMIN_ANALYTICS_CACHE_TTL_SECONDS:60}") int ttlSeconds) {
    this.ttlMs = Math.max(0, ttlSeconds) * 1000L;
  }

  @SuppressWarnings("unchecked")
  public <T> Map<String, Object> get(String key, Supplier<T> compute) {
    var e = entries.get(key);
    if (e == null || Instant.now().toEpochMilli() - e.at().toEpochMilli() > ttlMs) {
      e = new Entry(compute.get(), Instant.now());
      if (entries.size() > 500) entries.clear();
      entries.put(key, e);
    }
    return Map.of("data", e.value(), "last_updated", e.at().toString());
  }

  public void clear() {
    entries.clear();
  }
}
