package com.finora.telegram;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.stereotype.Component;

/** Localised bot texts (en, km) and Telegram-safe formatting of money and progress. */
@Component
public class TelegramText {
  private final ResourceBundleMessageSource source = new ResourceBundleMessageSource();

  public TelegramText() {
    source.setBasename("telegram/messages");
    source.setDefaultEncoding("UTF-8");
    source.setFallbackToSystemLocale(false);
    source.setAlwaysUseMessageFormat(false);
  }

  /** Message for the language; {n} placeholders are replaced with HTML-escaped arguments. */
  public String t(String lang, String key, Object... args) {
    String raw =
        source.getMessage(key, null, key, "km".equals(lang) ? Locale.forLanguageTag("km") : Locale.ENGLISH);
    for (int i = 0; i < args.length; i++) {
      Object a = args[i];
      String v = a instanceof Safe s ? s.html() : TelegramApi.html(a == null ? "" : a);
      raw = raw.replace("{" + i + "}", v);
    }
    return raw;
  }

  /** Pre-formatted HTML that must not be escaped again. */
  public record Safe(String html) {}

  public static Safe safe(String html) {
    return new Safe(html);
  }

  /** $1,234.50 or ៛12,000; masked in privacy mode; "Unavailable" for a missing conversion. */
  public String money(Object value, String currency, boolean hidden, String lang) {
    if (hidden) return t(lang, "masked");
    if (value == null) return t(lang, "unavailable");
    BigDecimal v = value instanceof BigDecimal b ? b : new BigDecimal(value.toString());
    boolean khr = "KHR".equals(currency);
    var f = new DecimalFormat(khr ? "#,##0" : "#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
    String body = f.format(v.abs().setScale(khr ? 0 : 2, RoundingMode.HALF_EVEN));
    return (v.signum() < 0 ? "−" : "") + (khr ? "៛" : "$") + body;
  }

  /** ███░░░░░░░ for a percentage (capped at 100%). */
  public static String bar(BigDecimal pct) {
    int filled =
        pct == null ? 0 : Math.max(0, Math.min(10, pct.divide(BigDecimal.TEN, 0, RoundingMode.DOWN).intValue()));
    return "█".repeat(filled) + "░".repeat(10 - filled);
  }

  public String date(LocalDate d, LocalDate today, String lang) {
    if (d.equals(today)) return t(lang, "btn.today");
    if (d.equals(today.minusDays(1))) return t(lang, "btn.yesterday");
    return d.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));
  }
}
