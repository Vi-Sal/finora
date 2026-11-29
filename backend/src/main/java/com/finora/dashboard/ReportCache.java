package com.finora.dashboard;

import com.finora.common.FinanceChanged;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Short-lived per-user cache of dashboard/analytics results. A user's entries are dropped as soon
 * as any change to their data commits (every ledger posting, web write, Telegram action or
 * recurring run publishes {@link FinanceChanged}); otherwise they expire after 60 seconds, so a
 * new day or an unaudited preference change shows up within a minute. Concurrent identical
 * requests share one computation. Single instance only (in memory).
 */
@Component
public class ReportCache {
  private static final long TTL_MS = 60_000;
  private static final int MAX_ENTRIES = 5_000;

  private record Key(UUID user, String kind, Object args) {}

  private record Entry(CompletableFuture<Object> value, long at) {}

  private final Map<Key, Entry> entries = new ConcurrentHashMap<>();
  /** Bumped on every change, so a result computed across a change is never kept. */
  private final Map<UUID, java.util.concurrent.atomic.AtomicLong> generation = new ConcurrentHashMap<>();

  private long gen(UUID user) {
    return generation.computeIfAbsent(user, u -> new java.util.concurrent.atomic.AtomicLong()).get();
  }

  @SuppressWarnings("unchecked")
  public <T> T get(UUID user, String kind, Object args, Supplier<T> compute) {
    var key = new Key(user, kind, args);
    long now = System.currentTimeMillis();
    var mine = new CompletableFuture<Object>();
    var entry =
        entries.compute(
            key, (k, old) -> old == null || now - old.at() > TTL_MS ? new Entry(mine, now) : old);
    if (entry.value() == mine) {
      long before = gen(user);
      try {
        mine.complete(compute.get());
        if (gen(user) != before) entries.remove(key, entry); // data changed meanwhile: don't keep it
      } catch (RuntimeException e) {
        entries.remove(key, entry);
        mine.completeExceptionally(e);
        throw e;
      }
      if (entries.size() > MAX_ENTRIES) entries.clear();
    }
    try {
      return (T) entry.value().get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    } catch (ExecutionException e) {
      if (e.getCause() instanceof RuntimeException r) throw r;
      throw new IllegalStateException(e.getCause());
    }
  }

  /** Any committed change to the user's data invalidates their cached reports. */
  @TransactionalEventListener(fallbackExecution = true)
  public void onChange(FinanceChanged e) {
    generation.computeIfAbsent(e.user(), u -> new java.util.concurrent.atomic.AtomicLong()).incrementAndGet();
    entries.keySet().removeIf(k -> k.user().equals(e.user()));
  }
}
