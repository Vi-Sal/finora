package com.finora;

import static org.junit.jupiter.api.Assertions.*;

import com.finora.common.FinanceChanged;
import com.finora.dashboard.ReportCache;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ReportCacheTest {
  @Test
  void reusesResultsUntilTheUsersDataChanges() throws Exception {
    var cache = new ReportCache();
    UUID dara = UUID.randomUUID(), sok = UUID.randomUUID();
    var runs = new AtomicInteger();
    assertEquals(1, (int) cache.get(dara, "summary", "nov", runs::incrementAndGet));
    assertEquals(1, (int) cache.get(dara, "summary", "nov", runs::incrementAndGet)); // cached
    assertEquals(2, (int) cache.get(dara, "summary", "dec", runs::incrementAndGet)); // other period
    assertEquals(3, (int) cache.get(sok, "summary", "nov", runs::incrementAndGet)); // other user
    // A change to Dara's data drops only Dara's entries.
    cache.onChange(new FinanceChanged(dara, "TRANSACTION_POSTED", "TELEGRAM", null));
    assertEquals(4, (int) cache.get(dara, "summary", "nov", runs::incrementAndGet));
    assertEquals(3, (int) cache.get(sok, "summary", "nov", runs::incrementAndGet));

    // Concurrent identical requests share one computation.
    var pool = Executors.newFixedThreadPool(4);
    var gate = new CountDownLatch(1);
    var slow = new AtomicInteger();
    Callable<Integer> call = () -> cache.get(dara, "insights", "nov", () -> {
      try { gate.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
      return slow.incrementAndGet();
    });
    var a = pool.submit(call); var b = pool.submit(call); var c = pool.submit(call);
    Thread.sleep(100);
    gate.countDown();
    assertEquals(1, a.get()); assertEquals(1, b.get()); assertEquals(1, c.get());
    assertEquals(1, slow.get());

    // A result computed while the data changed is used once but not kept.
    int first = cache.get(dara, "cash", "nov", () -> {
      cache.onChange(new FinanceChanged(dara, "WEB_UPDATE", "WEB", null));
      return 10;
    });
    assertEquals(10, first);
    assertEquals(11, (int) cache.get(dara, "cash", "nov", () -> 11));

    // Failures are not cached.
    assertThrows(IllegalStateException.class, () -> cache.get(dara, "trend", "nov", () -> { throw new IllegalStateException("db down"); }));
    assertEquals(5, (int) cache.get(dara, "trend", "nov", () -> 5));
    pool.shutdown();
  }
}
