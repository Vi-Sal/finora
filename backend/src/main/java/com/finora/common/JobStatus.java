package com.finora.common;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory record of background job runs and recent sanitized errors (exception class names only:
 * no messages, stack traces or data) for the administrator's System Health page.
 */
public final class JobStatus {
  private JobStatus() {}

  public record Run(String job, Instant lastSuccess, Instant lastFailure, String lastError) {}

  private static final Map<String, Run> RUNS = new ConcurrentHashMap<>();
  private static final Deque<Map<String, Object>> ERRORS = new ArrayDeque<>();

  public static void ok(String job) {
    RUNS.merge(job, new Run(job, Instant.now(), null, null), (a, b) -> new Run(job, Instant.now(), a.lastFailure(), a.lastError()));
  }

  public static void fail(String job, Throwable e) {
    String type = e == null ? "Error" : e.getClass().getSimpleName();
    RUNS.merge(job, new Run(job, null, Instant.now(), type), (a, b) -> new Run(job, a.lastSuccess(), Instant.now(), type));
    synchronized (ERRORS) {
      ERRORS.addFirst(Map.of("at", Instant.now().toString(), "source", job, "type", type));
      while (ERRORS.size() > 30) ERRORS.removeLast();
    }
  }

  public static Collection<Run> runs() {
    return new TreeMap<>(RUNS).values();
  }

  public static List<Map<String, Object>> errors() {
    synchronized (ERRORS) {
      return new ArrayList<>(ERRORS);
    }
  }
}
