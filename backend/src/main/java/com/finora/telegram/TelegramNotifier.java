package com.finora.telegram;

import com.finora.common.Db;
import com.finora.dashboard.Reports;
import com.finora.telegram.TelegramStore.Permission;
import java.time.*;
import java.time.temporal.IsoFields;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Delivers Finora alerts and opt-in summaries to linked Telegram accounts through the outbox.
 * Everything is deduplicated by key, respects quiet hours and permissions, and is safe to run
 * repeatedly (scheduled task, protected scheduler endpoint, or after a restart).
 */
@Service
public class TelegramNotifier {
  private final Db db;
  private final TelegramProperties props;
  private final TelegramStore store;
  private final TelegramOutbox out;
  private final TelegramText text;
  private final Reports reports;

  public TelegramNotifier(Db db, TelegramProperties props, TelegramStore store, TelegramOutbox out, TelegramText text, Reports reports) {
    this.db = db;
    this.props = props;
    this.store = store;
    this.out = out;
    this.text = text;
    this.reports = reports;
  }

  @Scheduled(fixedDelay = 60000, initialDelay = 20000)
  public void tick() {
    if (props.ready() && props.notificationsEnabled) processDue();
  }

  /** Queues every due alert and summary. Returns how many messages were queued. */
  public int processDue() {
    com.finora.common.JobStatus.ok("telegram-notifications");
    int queued = 0;
    for (var row :
        db.rows(
            """
            select a.id,a.user_id,a.telegram_chat_id chat,a.linked_at,p.*,u.timezone
            from telegram_accounts a join telegram_preferences p on p.telegram_account_id=a.id
            join users x on x.id=a.user_id join user_preferences u on u.user_id=a.user_id
            join user_roles ur on ur.user_id=a.user_id
            where a.status='CONNECTED' and x.status='ACTIVE' and ur.role_id=1 limit 500
            """)) {
      try {
        queued += account(row);
      } catch (RuntimeException ex) {
        // One account never blocks the others.
      }
    }
    out.flush();
    return queued;
  }

  private int account(Map<String, Object> r) {
    UUID account = (UUID) r.get("id"), user = (UUID) r.get("user_id");
    long chat = ((Number) r.get("chat")).longValue();
    String lang = (String) r.get("language");
    boolean hide = Boolean.TRUE.equals(r.get("privacy_mode"));
    ZoneId zone = ZoneId.of((String) r.get("timezone"));
    ZonedDateTime now = ZonedDateTime.now(zone);
    Instant at = afterQuietHours(r, now);
    int queued = 0;

    if (store.allowed(account, Permission.RECEIVE_NOTIFICATIONS)) {
      for (var n :
          db.rows(
              """
              select n.id,n.kind,n.title,n.body from notifications n where n.user_id=:u and n.created_at>:since
                and not exists (select 1 from telegram_notification_deliveries d where d.notification_id=n.id)
              order by n.created_at limit 10
              """,
              "u",
              user,
              "since",
              r.get("linked_at"))) {
        String kind = (String) n.get("kind");
        boolean wanted =
            switch (kind) {
              case "BUDGET_WARNING", "BUDGET_EXCEEDED" -> Boolean.TRUE.equals(r.get("budget_alerts"));
              case "UPCOMING", "OVERDUE" -> Boolean.TRUE.equals(r.get("bill_reminders"));
              case "SAVING_DUE" -> Boolean.TRUE.equals(r.get("saving_reminders"));
              case "GOAL_COMPLETED" -> true;
              default -> false;
            };
        db.run(
            "insert into telegram_notification_deliveries(notification_id,telegram_account_id) values(:n,:a) on conflict do nothing",
            "n",
            n.get("id"),
            "a",
            account);
        if (!wanted) continue;
        String icon = kind.startsWith("BUDGET") ? "⚠️ " : kind.equals("GOAL_COMPLETED") ? "🎉 " : kind.equals("SAVING_DUE") ? "🎯 " : "🧾 ";
        String body = icon + "<b>" + TelegramApi.html(n.get("title")) + "</b>\n" + TelegramApi.html(n.get("body"));
        var keyboard =
            kind.equals("UPCOMING") || kind.equals("OVERDUE")
                ? TelegramApi.keyboard(List.of(TelegramApi.button(text.t(lang, "btn.bills"), "m:bills")))
                : TelegramApi.keyboard(List.of(TelegramApi.button(text.t(lang, "btn.home"), "m:home")));
        out.enqueue(account, chat, kind, "sendMessage", message(chat, body, keyboard), "alert:" + n.get("id"), at);
        queued++;
      }
    }

    if (!store.allowed(account, Permission.RECEIVE_REPORTS)) return queued;
    String cur = (String) db.row("select currency from user_preferences where user_id=:u", "u", user).get("currency");
    LocalDate today = now.toLocalDate();
    var healthPreferences=db.rows("select weekly,monthly from financial_health_settings where user_id=:u and (weekly or monthly)","u",user);
    if (!healthPreferences.isEmpty() && store.allowed(account,Permission.VIEW_SUMMARIES)) {
      var preference=healthPreferences.getFirst();
      var week=today.with(java.time.DayOfWeek.MONDAY);
      var month=YearMonth.from(today).minusMonths(1);
      var keyboard=TelegramApi.keyboard(List.of(TelegramApi.link(text.t(lang,"btn.web"),props.baseUrl+"/financial-health")));
      if (Boolean.TRUE.equals(preference.get("weekly")) && !db.rows(
          "select 1 from financial_health_scores where user_id=:u and kind='DAILY' and day>=:d and score is not null limit 1","u",user,"d",week.minusDays(7)).isEmpty()) {
        out.enqueue(account,chat,"HEALTH_WEEKLY","sendMessage",message(chat,text.t(lang,"health.weekly"),keyboard),"health-weekly:"+account+":"+week,at);
      }
      if (Boolean.TRUE.equals(preference.get("monthly")) && !db.rows(
          "select 1 from financial_health_scores where user_id=:u and kind='MONTHLY' and day=:d","u",user,"d",month.atEndOfMonth()).isEmpty()) {
        out.enqueue(account,chat,"HEALTH_MONTHLY","sendMessage",message(chat,text.t(lang,"health.monthly"),keyboard),"health-monthly:"+account+":"+month,at);
      }
    }
    if (Boolean.TRUE.equals(r.get("daily_summary_enabled"))
        && !now.toLocalTime().isBefore(((java.sql.Time) r.get("daily_summary_time")).toLocalTime())) {
      var p = new Reports.Period(user, today, today, cur, null);
      var totals = reports.totals(p);
      long count = ((Number) db.row("select count(*) n from transactions where user_id=:u and status='POSTED' and transaction_date=:d", "u", user, "d", today).get("n")).longValue();
      String body =
          text.t(lang, "notify.summary.daily") + "\n\n"
              + text.t(lang, "report.body",
                  TelegramText.safe(text.money(totals.get("income"), cur, hide, lang)),
                  TelegramText.safe(text.money(totals.get("expenses"), cur, hide, lang)),
                  TelegramText.safe(text.money(totals.get("net"), cur, hide, lang)),
                  TelegramText.safe(text.money(totals.get("savings"), cur, hide, lang)),
                  "—")
              + "\n" + text.t(lang, "notify.transactions", count);
      out.enqueue(account, chat, "DAILY_SUMMARY", "sendMessage", message(chat, body, null), "daily:" + account + ":" + today, at);
      queued++;
    }
    if (Boolean.TRUE.equals(r.get("weekly_summary_enabled"))
        && now.getDayOfWeek().getValue() == ((Number) r.get("weekly_summary_day")).intValue()
        && !now.toLocalTime().isBefore(((java.sql.Time) r.get("weekly_summary_time")).toLocalTime())) {
      var p = new Reports.Period(user, today.minusDays(6), today, cur, null);
      String key = "weekly:" + account + ":" + today.get(IsoFields.WEEK_BASED_YEAR) + "-" + today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
      out.enqueue(account, chat, "WEEKLY_SUMMARY", "sendMessage", message(chat, text.t(lang, "notify.summary.weekly") + "\n\n" + body(lang, p, hide), null), key, at);
      queued++;
    }
    if (Boolean.TRUE.equals(r.get("monthly_summary_enabled")) && today.getDayOfMonth() == 1 && now.getHour() >= 9) {
      var last = YearMonth.from(today).minusMonths(1);
      var p = new Reports.Period(user, last.atDay(1), last.atEndOfMonth(), cur, null);
      out.enqueue(account, chat, "MONTHLY_SUMMARY", "sendMessage", message(chat, text.t(lang, "notify.summary.monthly") + "\n\n" + body(lang, p, hide), null), "monthly:" + account + ":" + last, at);
      queued++;
    }
    return queued;
  }

  private String body(String lang, Reports.Period p, boolean hide) {
    var s = reports.totals(p);
    var rate = (java.math.BigDecimal) s.get("savings_rate");
    return text.t(lang, "report.body",
        TelegramText.safe(text.money(s.get("income"), p.currency(), hide, lang)),
        TelegramText.safe(text.money(s.get("expenses"), p.currency(), hide, lang)),
        TelegramText.safe(text.money(s.get("net"), p.currency(), hide, lang)),
        TelegramText.safe(text.money(s.get("savings"), p.currency(), hide, lang)),
        rate == null || hide ? "—" : rate.stripTrailingZeros().toPlainString() + "%");
  }

  private static Map<String, Object> message(long chat, String body, Map<String, Object> keyboard) {
    var m = new LinkedHashMap<String, Object>();
    m.put("chat_id", chat);
    m.put("text", body);
    m.put("parse_mode", "HTML");
    m.put("protect_content", true);
    if (keyboard != null) m.put("reply_markup", keyboard);
    return m;
  }

  /** Delivery instant: now, or the end of the user's quiet hours. */
  static Instant afterQuietHours(Map<String, Object> r, ZonedDateTime now) {
    if (r.get("quiet_start") == null || r.get("quiet_end") == null) return null;
    LocalTime start = ((java.sql.Time) r.get("quiet_start")).toLocalTime(), end = ((java.sql.Time) r.get("quiet_end")).toLocalTime();
    LocalTime t = now.toLocalTime();
    boolean quiet = start.isBefore(end) ? !t.isBefore(start) && t.isBefore(end) : !t.isBefore(start) || t.isBefore(end);
    if (!quiet) return null;
    var endToday = now.with(end);
    return (endToday.isAfter(now) ? endToday : endToday.plusDays(1)).toInstant();
  }
}
