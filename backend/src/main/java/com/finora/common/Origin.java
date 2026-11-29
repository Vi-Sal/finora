package com.finora.common;

import java.util.function.Supplier;

/**
 * Where the current financial operation comes from, recorded in {@code transactions.source}.
 * Defaults to WEB; the Telegram bot and the recurring scheduler run their work inside {@link #as}.
 */
public final class Origin {
  private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

  private Origin() {}

  public static String current() {
    var v = CURRENT.get();
    return v == null ? "WEB" : v;
  }

  public static <T> T as(String source, Supplier<T> work) {
    var previous = CURRENT.get();
    CURRENT.set(source);
    try {
      return work.get();
    } finally {
      if (previous == null) CURRENT.remove();
      else CURRENT.set(previous);
    }
  }
}
