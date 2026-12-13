package com.finora.telegram;

import static com.finora.telegram.TelegramApi.*;
import static com.finora.telegram.TelegramStore.Permission.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.finora.budget.Budgets;
import com.finora.common.Db;
import com.finora.dashboard.Reports;
import com.finora.recurring.Recurrence;
import com.finora.recurring.Recurring;
import com.finora.saving.Savings;
import com.finora.telegram.TelegramStore.Account;
import com.finora.telegram.TelegramStore.Pending;
import com.finora.telegram.TelegramStore.Permission;
import com.finora.telegram.TransactionTextParser.*;
import com.finora.transaction.Ledger;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.TextStyle;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Finora Bot: routes commands, natural-language messages and button presses to the shared
 * financial services. Every mutation is a draft that the user confirms; confirmation runs the
 * existing service once, under the draft's own idempotency key.
 */
@Service
public class TelegramBot {
  /** Central command registry: drives /help, setMyCommands and permission checks. */
  public record Command(String name, String en, String km, Permission permission, boolean linked) {}

  public static final List<Command> COMMANDS =
      List.of(
          new Command("start", "Welcome and account connection", "ស្វាគមន៍ និងភ្ជាប់គណនី", null, false),
          new Command("menu", "Main menu", "ម៉ឺនុយដើម", null, true),
          new Command("help", "Commands and examples", "ពាក្យបញ្ជា និងឧទាហរណ៍", null, false),
          new Command("dashboard", "Financial overview", "ទិដ្ឋភាពហិរញ្ញវត្ថុ", VIEW_SUMMARIES, true),
          new Command("expense", "Record an expense", "កត់ត្រាចំណាយ", RECORD_TRANSACTIONS, true),
          new Command("income", "Record income", "កត់ត្រាចំណូល", RECORD_TRANSACTIONS, true),
          new Command("transfer", "Record a wallet transfer", "កត់ត្រាការផ្ទេរ", TRANSFERS, true),
          new Command("transactions", "Recent transactions", "ប្រតិបត្តិការថ្មីៗ", VIEW_HISTORY, true),
          new Command("today", "Today's transactions", "ប្រតិបត្តិការថ្ងៃនេះ", VIEW_HISTORY, true),
          new Command("yesterday", "Yesterday's transactions", "ប្រតិបត្តិការម្សិលមិញ", VIEW_HISTORY, true),
          new Command("search", "Search transactions", "ស្វែងរកប្រតិបត្តិការ", VIEW_HISTORY, true),
          new Command("edit", "Edit a transaction on Finora Web", "កែប្រតិបត្តិការនៅ Finora Web", VIEW_HISTORY, true),
          new Command("delete", "Delete a transaction", "លុបប្រតិបត្តិការ", DELETE_TRANSACTIONS, true),
          new Command("undo", "Undo your last Telegram entry", "មិនធ្វើវិញការកត់ត្រាចុងក្រោយ", RECORD_TRANSACTIONS, true),
          new Command("wallets", "Wallets and balances", "កាបូប និងសមតុល្យ", VIEW_BALANCES, true),
          new Command("balance", "View balances", "មើលសមតុល្យ", VIEW_BALANCES, true),
          new Command("defaultwallet", "Default expense wallet", "កាបូបលំនាំដើម", RECORD_TRANSACTIONS, true),
          new Command("categories", "List categories", "បញ្ជីប្រភេទ", RECORD_TRANSACTIONS, true),
          new Command("goals", "Saving goals", "គោលដៅសន្សំ", VIEW_GOALS, true),
          new Command("save", "Add a saving contribution", "ដាក់សន្សំ", MANAGE_SAVINGS, true),
          new Command("withdraw", "Release a saving allocation", "ដកប្រាក់សន្សំ", MANAGE_SAVINGS, true),
          new Command("budgets", "Budgets", "ថវិកា", VIEW_BUDGETS, true),
          new Command("remaining", "Remaining budget", "ថវិកានៅសល់", VIEW_BUDGETS, true),
          new Command("safetospend", "Safe-to-spend estimate", "ប្រាក់អាចចាយបាន", VIEW_SUMMARIES, true),
          new Command("summary", "This month's summary", "សង្ខេបខែនេះ", VIEW_SUMMARIES, true),
          new Command("weekly", "Weekly report", "របាយការណ៍ប្រចាំសប្តាហ៍", VIEW_SUMMARIES, true),
          new Command("monthly", "Monthly report", "របាយការណ៍ប្រចាំខែ", VIEW_SUMMARIES, true),
          new Command("yearly", "Yearly report", "របាយការណ៍ប្រចាំឆ្នាំ", VIEW_SUMMARIES, true),
          new Command("spending", "Spending by category", "ចំណាយតាមប្រភេទ", VIEW_SUMMARIES, true),
          new Command("cashflow", "Income versus expenses", "ចំណូល និងចំណាយ", VIEW_SUMMARIES, true),
          new Command("health", "Financial Health", "សុខភាពហិរញ្ញវត្ថុ", VIEW_SUMMARIES, true),
          new Command("healthscore", "Score breakdown", "ព័ត៌មានលម្អិតពិន្ទុ", VIEW_SUMMARIES, true),
          new Command("healthhistory", "Score history", "ប្រវត្តិពិន្ទុ", VIEW_SUMMARIES, true),
          new Command("healthtips", "Improvement tips", "គន្លឹះកែលម្អ", VIEW_SUMMARIES, true),
          new Command("healthreport", "Monthly health report", "របាយការណ៍ប្រចាំខែ", VIEW_SUMMARIES, true),
          new Command("healthsimulate", "Financial simulator", "ការក្លែងស្ថានការណ៍ហិរញ្ញវត្ថុ", VIEW_SUMMARIES, true),
          new Command("emergencyfund", "Emergency fund", "មូលនិធិបន្ទាន់", VIEW_SUMMARIES, true),
          new Command("healthachievements", "Financial achievements", "សមិទ្ធផលហិរញ្ញវត្ថុ", VIEW_SUMMARIES, true),
          new Command("healthnotifications", "Health notifications", "ការជូនដំណឹងសុខភាពហិរញ្ញវត្ថុ", VIEW_SUMMARIES, true),
          new Command("insights", "Financial insights", "ការយល់ដឹងហិរញ្ញវត្ថុ", VIEW_SUMMARIES, true),
          new Command("report", "Monthly report with navigation", "របាយការណ៍ខែ", VIEW_SUMMARIES, true),
          new Command("calendar", "Upcoming financial activities", "ប្រតិទិនហិរញ្ញវត្ថុ", VIEW_SUMMARIES, true),
          new Command("bills", "Upcoming bills", "វិក្កយបត្រខាងមុខ", VIEW_SUMMARIES, true),
          new Command("subscriptions", "Recurring expenses", "ការជាវប្រចាំ", VIEW_SUMMARIES, true),
          new Command("recurring", "Recurring transactions", "ប្រតិបត្តិការប្រចាំ", VIEW_SUMMARIES, true),
          new Command("notifications", "Recent alerts", "ការជូនដំណឹង", RECEIVE_NOTIFICATIONS, true),
          new Command("export", "Export your data on Finora Web", "នាំចេញទិន្នន័យ", null, true),
          new Command("web", "Open Finora Web", "បើក Finora Web", null, false),
          new Command("settings", "Telegram preferences", "ការកំណត់ Telegram", null, true),
          new Command("privacy", "Hide or show amounts", "លាក់ ឬបង្ហាញចំនួនទឹកប្រាក់", null, true),
          new Command("language", "English or Khmer", "ភាសាអង់គ្លេស ឬខ្មែរ", null, true),
          new Command("currency", "Report currency", "រូបិយប័ណ្ណរបាយការណ៍", null, true),
          new Command("account", "Linked account details", "ព័ត៌មានគណនី", null, true),
          new Command("phone", "Share your phone number", "ចែករំលែកលេខទូរស័ព្ទ", null, true),
          new Command("link", "Connect your Finora account", "ភ្ជាប់គណនី Finora", null, false),
          new Command("cancel", "Cancel the current operation", "បោះបង់សកម្មភាព", null, false));

  private final Db db;
  private final TelegramStore store;
  private final TelegramOutbox out;
  private final TelegramText text;
  private final TelegramActor actor;
  private final TelegramProperties props;
  private final TelegramLinks links;
  private final Ledger ledger;
  private final Reports reports;
  private final Savings savings;
  private final Recurrence recurrence;
  private final Recurring recurring;
  private final TransactionTemplate tx;
  private final AdminAlerts alerts;
  private final TelegramIdentity identity;

  @org.springframework.beans.factory.annotation.Autowired
  private TelegramAvatars avatars;
  private final com.finora.financialhealth.HealthService health;
  private final Map<Long, long[]> rate = new ConcurrentHashMap<>();

  public TelegramBot(
      Db db,
      TelegramStore store,
      TelegramOutbox out,
      TelegramText text,
      TelegramActor actor,
      TelegramProperties props,
      TelegramLinks links,
      Ledger ledger,
      Reports reports,
      Savings savings,
      Recurrence recurrence,
      Recurring recurring,
      TransactionTemplate tx,
      AdminAlerts alerts,
      TelegramIdentity identity,
      com.finora.financialhealth.HealthService health) {
    this.health=health;
    this.db = db;
    this.alerts = alerts;
    this.identity = identity;
    this.store = store;
    this.out = out;
    this.text = text;
    this.actor = actor;
    this.props = props;
    this.links = links;
    this.ledger = ledger;
    this.reports = reports;
    this.savings = savings;
    this.recurrence = recurrence;
    this.recurring = recurring;
    this.tx = tx;
  }

  /** Per-update context. */
  private record Ctx(Account a, long chat, Long messageId, String lang, String callbackId) {}

  // ================================================================== entry

  public void handle(JsonNode update) {
    if (update.has("my_chat_member")) {
      membership(update.path("my_chat_member"));
      return;
    }
    JsonNode message = update.has("callback_query") ? update.path("callback_query").path("message") : update.path("message");
    JsonNode from = update.has("callback_query") ? update.path("callback_query").path("from") : message.path("from");
    long user = from.path("id").asLong(0), chat = message.path("chat").path("id").asLong(0);
    String callbackId = update.has("callback_query") ? update.path("callback_query").path("id").asText() : null;
    if (user == 0 || chat == 0 || from.path("is_bot").asBoolean(false) || alerts.isAdminChat(chat)) return;
    String lang = from.path("language_code").asText("en").startsWith("km") ? "km" : "en";
    if (props.privateChatOnly && !"private".equals(message.path("chat").path("type").asText())) {
      if (callbackId != null) out.answer(callbackId, null);
      out.message(null, chat, text.t(lang, "group.only.private"), null);
      return;
    }
    if (limited(user)) {
      if (callbackId != null) out.answer(callbackId, text.t(lang, "rate.limited"));
      return;
    }
    String input = update.has("callback_query") ? null : message.path("text").asText("").strip();
    // Registration, migration and phone sharing never reach the financial bot.
    if (identity.handle(update, message, from, chat, lang, input, callbackId)) return;
    var account = store.byTelegramUser(user);
    account.ifPresent(
        a -> {
          store.touch(a.id());
          identity.refreshProfile(a.id(), a.userId(), from);
          avatars.refreshIfStale(a.userId());
        });

    // Unlinked: only welcome, help and the /start link flow; never financial data.
    if (account.isEmpty()) {
      if (callbackId != null) out.answer(callbackId, null);
      if (input != null && input.startsWith("/start link_")) {
        links.startFromTelegram(input.substring("/start link_".length()).strip(), from, chat, lang);
        return;
      }
      if (input != null && input.startsWith("/help")) {
        help(new Ctx(null, chat, null, lang, null));
        return;
      }
      welcome(chat, lang);
      return;
    }
    var a = account.get();
    if (!identity.financeAllowed(a.userId())) {
      if (callbackId != null) out.answer(callbackId, null);
      out.message(null, chat, text.t(lang, "auth.finance.unavailable"), null);
      return;
    }
    var ctx =
        new Ctx(a, chat, message.path("message_id").asLong(), a.language(), callbackId);
    if (a.chatId() != chat) return; // links are bound to the private chat they were made in
    try {
      if (callbackId != null) callback(ctx, update.path("callback_query").path("data").asText(""));
      else if (input.startsWith("/")) command(ctx, input);
      else if (message.has("photo") || message.has("document") || message.has("voice"))
        reply(ctx, "📷 " + text.t(ctx.lang(), "perm.denied"), home(ctx));
      else freeText(ctx, input);
    } catch (ResponseStatusException ex) {
      reply(ctx, text.t(ctx.lang(), "fail", Objects.toString(ex.getReason(), "")), home(ctx));
    } finally {
      if (callbackId != null) out.answer(callbackId, null);
    }
  }

  private boolean limited(long user) {
    long now = System.currentTimeMillis() / 60000;
    var w = rate.compute(user, (k, v) -> v == null || v[0] != now ? new long[] {now, 1} : new long[] {now, v[1] + 1});
    if (rate.size() > 5000) rate.clear();
    return w[1] > 40;
  }

  private void membership(JsonNode m) {
    long user = m.path("from").path("id").asLong();
    String status = m.path("new_chat_member").path("status").asText();
    if (status.equals("kicked"))
      db.run(
          "update telegram_accounts set status='BLOCKED',updated_at=now() where telegram_user_id=:t and status='CONNECTED'",
          "t",
          user);
    else if (status.equals("member"))
      db.run(
          "update telegram_accounts set status='CONNECTED',updated_at=now() where telegram_user_id=:t and status='BLOCKED'",
          "t",
          user);
  }

  // ================================================================== commands

  private void command(Ctx c, String input) {
    String name = input.substring(1).split("[\\s@]", 2)[0].toLowerCase(Locale.ROOT);
    String args = input.contains(" ") ? input.substring(input.indexOf(' ') + 1).strip() : "";
    if (name.equals("unlink")) {
      // Not advertised any more: Telegram is the account's verified recovery channel (Finora 1.7).
      reply(c, text.t(c.lang(), "auth.unlink.blocked"), home(c));
      return;
    }
    var cmd = COMMANDS.stream().filter(x -> x.name().equals(name)).findFirst();
    if (cmd.isEmpty()) {
      reply(c, text.t(c.lang(), "parse.unknown"), home(c));
      return;
    }
    if (cmd.get().permission() != null && !store.allowed(c.a().id(), cmd.get().permission())) {
      reply(c, text.t(c.lang(), "perm.denied"), webButton(c, "/settings"));
      return;
    }
    if (!name.equals("cancel") && !name.equals("start") && !name.equals("menu")) store.endConversation(c.a().id());
    switch (name) {
      case "start", "menu", "dashboard" -> menu(c);
      case "help" -> help(c);
      case "cancel" -> {
        store.cancelAll(c.a().id());
        reply(c, text.t(c.lang(), "draft.cancelled"), home(c));
      }
      case "expense", "income" -> {
        if (args.isBlank()) ask(c, name.equals("income") ? "INCOME" : "EXPENSE");
        else draft(c, (name.equals("income") && !args.startsWith("+") ? "+" : "") + args, name.toUpperCase(Locale.ROOT));
      }
      case "transfer" -> {
        if (args.isBlank()) {
          store.startConversation(c.a().id(), "TRANSFER", "WAITING_FOR_TEXT", store.node());
          reply(c, text.t(c.lang(), "ask.transfer"), home(c));
        } else draft(c, "transfer " + args, "TRANSFER");
      }
      case "transactions" -> transactions(c, "recent", 0, null);
      case "today" -> transactions(c, "today", 0, null);
      case "yesterday" -> transactions(c, "yesterday", 0, null);
      case "search" -> {
        if (args.isBlank()) {
          store.startConversation(c.a().id(), "SEARCH", "WAITING_FOR_TEXT", store.node());
          reply(c, text.t(c.lang(), "ask.search"), home(c));
        } else transactions(c, "search", 0, args);
      }
      case "edit" -> chooseTransaction(c, "edit");
      case "delete" -> chooseTransaction(c, "delete");
      case "undo" -> undo(c);
      case "wallets", "balance" -> wallets(c);
      case "defaultwallet" -> defaultWallet(c);
      case "categories" -> categories(c);
      case "goals" -> goals(c);
      case "save", "withdraw" -> {
        if (args.isBlank()) reply(c, text.t(c.lang(), "parse.goal", goalNames(c)), home(c));
        else draft(c, (name.equals("save") ? "save " : "withdraw goal ") + args, null);
      }
      case "budgets", "remaining" -> budgets(c);
      case "safetospend" -> safeToSpend(c);
      case "summary", "monthly", "report" -> report(c, YearMonth.now(zone(c)), false);
      case "weekly" -> period(c, "weekly");
      case "yearly" -> period(c, "yearly");
      case "spending" -> spending(c);
      case "cashflow" -> period(c, "cashflow");
      case "health", "healthscore", "healthhistory", "healthtips", "healthreport", "healthsimulate", "emergencyfund", "healthachievements", "healthnotifications" -> financialHealth(c,name);
      case "insights" -> insights(c);
      case "calendar" -> calendar(c);
      case "bills", "subscriptions", "recurring" -> bills(c, name);
      case "notifications" -> notifications(c);
      case "export" -> reply(c, text.t(c.lang(), "export.body"), webButton(c, "/settings"));
      case "web" -> reply(c, "🌐 Finora Web", webButton(c, "/dashboard"));
      case "settings" -> settings(c);
      case "privacy" -> privacy(c, null);
      case "language" ->
          reply(c, text.t(c.lang(), "lang.choose"), keyboard(List.of(button("English", "lang:en"), button("ខ្មែរ", "lang:km"))));
      case "currency" ->
          reply(c, text.t(c.lang(), "currency.choose"), keyboard(List.of(button("USD $", "cur:USD"), button("KHR ៛", "cur:KHR"))));
      case "account" -> account(c);
      case "phone" -> identity.askPhone(c.chat(), c.lang());
      case "link" -> reply(c, text.t(c.lang(), "link.already"), home(c));
      default -> reply(c, text.t(c.lang(), "parse.unknown"), home(c));
    }
  }

  private void freeText(Ctx c, String input) {
    var conv = store.conversation(c.a().id());
    if (conv.isPresent()) {
      String type = (String) conv.get().get("conversation_type");
      var conversationState=store.state(conv.get());
      store.endConversation(c.a().id());
      switch (type) {
        case "EXPENSE" -> {
          draft(c, input, "EXPENSE");
          return;
        }
        case "INCOME" -> {
          draft(c, input.startsWith("+") ? input : "+" + input, "INCOME");
          return;
        }
        case "TRANSFER" -> {
          draft(c, input.toLowerCase(Locale.ROOT).startsWith("transfer") ? input : "transfer " + input, "TRANSFER");
          return;
        }
        case "HEALTH_SIMULATION" -> {
          simulateHealth(c,input,conversationState.path("scenario").asText("purchase"));
          return;
        }
        case "SEARCH" -> {
          transactions(c, "search", 0, input);
          return;
        }
        default -> {}
      }
    }
    draft(c, input, null);
  }

  // ================================================================== menu & help

  private void welcome(long chat, String lang) {
    out.message(
        null,
        chat,
        text.t(lang, "welcome.title") + "\n" + text.t(lang, "welcome.body"),
        keyboard(
            List.of(link(text.t(lang, "btn.connect"), props.baseUrl + "/settings?connect=telegram")),
            List.of(link(text.t(lang, "btn.web"), props.baseUrl)),
            List.of(button(text.t(lang, "btn.help"), "m:help"))));
  }

  private void menu(Ctx c) {
    var s = summary(c, monthPeriod(c, YearMonth.now(zone(c))));
    String cur = (String) s.get("currency");
    boolean hide = c.a().privacy() || !store.allowed(c.a().id(), VIEW_SUMMARIES);
    String name = (String) db.row("select full_name from users where id=:u", "u", c.a().userId()).get("full_name");
    String body =
        text.t(c.lang(), "menu.title")
            + "\n\n"
            + text.t(c.lang(), "menu.welcome", name.split(" ")[0])
            + "\n\n"
            + text.t(
                c.lang(),
                "menu.overview",
                monthName(YearMonth.now(zone(c)), c.lang()),
                TelegramText.safe(text.money(s.get("balance"), cur, hide || !store.allowed(c.a().id(), VIEW_BALANCES), c.lang())),
                TelegramText.safe(text.money(s.get("income"), cur, hide, c.lang())),
                TelegramText.safe(text.money(s.get("expenses"), cur, hide, c.lang())),
                TelegramText.safe(text.money(s.get("savings"), cur, hide, c.lang())));
    String l = c.lang();
    var rows =
        List.of(
            List.of(button(text.t(l, "btn.addexpense"), "m:expense"), button(text.t(l, "btn.addincome"), "m:income")),
            List.of(button(text.t(l, "btn.transfer"), "m:transfer"), button(text.t(l, "btn.wallets"), "m:wallets")),
            List.of(button(text.t(l, "btn.transactions"), "m:transactions"), button(text.t(l, "btn.goals"), "m:goals")),
            List.of(button(text.t(l, "btn.dashboard"), "m:report"), button(text.t(l, "btn.budgets"), "m:budgets")),
            List.of(button(text.t(l, "btn.bills"), "m:bills"), button(text.t(l, "btn.calendar"), "m:calendar")),
            List.of(button(text.t(l, "btn.analytics"), "m:spending"), button(text.t(l, "btn.notifications"), "m:notifications")),
            List.of(button(healthLabel(c,"health"), "m:health")),
            List.of(button(text.t(l, "btn.settings"), "m:settings"), button(text.t(l, "btn.help"), "m:help")),
            List.of(link(text.t(l, "btn.web"), props.baseUrl + "/dashboard")));
    show(c, body, keyboard(rows));
  }

  private void help(Ctx c) {
    var sb = new StringBuilder(text.t(c.lang(), "help.title")).append('\n');
    for (var cmd : COMMANDS)
      if (c.a() != null || !cmd.linked())
        sb.append("/").append(cmd.name()).append(" — ").append(html("km".equals(c.lang()) ? cmd.km() : cmd.en())).append('\n');
    out.message(c.a() == null ? null : c.a().id(), c.chat(), sb.toString(), c.a() == null ? null : home(c));
  }

  // ================================================================== drafts

  private void ask(Ctx c, String type) {
    store.startConversation(c.a().id(), type, "WAITING_FOR_AMOUNT", store.node());
    reply(c, text.t(c.lang(), type.equals("INCOME") ? "ask.amount.income" : "ask.amount"), home(c));
  }

  private Context parseContext(Ctx c) {
    UUID u = c.a().userId();
    var wallets =
        db.rows("select id,name,currency from wallets where user_id=:u and not archived order by position,created_at", "u", u).stream()
            .map(r -> new TransactionTextParser.Wallet((UUID) r.get("id"), (String) r.get("name"), (String) r.get("currency")))
            .toList();
    var categories =
        db.rows("select id,name,type from categories where user_id=:u and not archived order by favorite desc,name", "u", u).stream()
            .map(r -> new Category((UUID) r.get("id"), (String) r.get("name"), (String) r.get("type")))
            .toList();
    var goals =
        db.rows("select id,name,currency from saving_goals where user_id=:u and status in ('ACTIVE','PAUSED','COMPLETED')", "u", u).stream()
            .map(r -> new Goal((UUID) r.get("id"), (String) r.get("name"), (String) r.get("currency")))
            .toList();
    Map<String, UUID> catAliases = new HashMap<>(), walletAliases = new HashMap<>();
    db.rows("select alias,category_id from telegram_category_aliases where user_id=:u", "u", u)
        .forEach(r -> catAliases.put((String) r.get("alias"), (UUID) r.get("category_id")));
    db.rows("select alias,wallet_id from telegram_wallet_aliases where user_id=:u", "u", u)
        .forEach(r -> walletAliases.put((String) r.get("alias"), (UUID) r.get("wallet_id")));
    var w = defaultWallet(c, null, wallets);
    String currency = w != null ? w.currency() : (String) prefs(c).get("currency");
    return new Context(wallets, categories, goals, catAliases, walletAliases, db.today(u), currency);
  }

  private TransactionTextParser.Wallet defaultWallet(Ctx c, String currency, List<TransactionTextParser.Wallet> wallets) {
    UUID preferred = c.a().expenseWallet() != null ? c.a().expenseWallet() : (UUID) prefs(c).get("default_wallet");
    var match = wallets.stream().filter(w -> w.id().equals(preferred) && (currency == null || w.currency().equals(currency))).findFirst();
    if (match.isPresent()) return match.get();
    return wallets.stream().filter(w -> currency == null || w.currency().equals(currency)).findFirst().orElse(null);
  }

  /** Parses a message and shows a confirmation draft, or explains what is missing. */
  private void draft(Ctx c, String input, String forced) {
    var context = parseContext(c);
    if (context.wallets().isEmpty()) {
      reply(c, text.t(c.lang(), "need.wallet"), webButton(c, "/wallets"));
      return;
    }
    var d = TransactionTextParser.parse(input, context);
    var intent = d.intent();
    if ("EXPENSE".equals(forced) && intent == Intent.INCOME) intent = Intent.EXPENSE;
    if (intent == Intent.BALANCE_QUERY) {
      wallets(c);
      return;
    }
    if (intent == Intent.REPORT_QUERY) {
      report(c, YearMonth.now(zone(c)), false);
      return;
    }
    var problems = new ArrayList<>(d.problems());
    problems.remove("ambiguous_wallet");
    // For income and expenses a mismatching wallet is simply replaced by one in the amount's
    // currency; a transfer must never be booked in a currency the user did not type.
    if (intent == Intent.EXPENSE || intent == Intent.INCOME) problems.remove("currency_mismatch");
    String currency = d.currency();
    if ((intent == Intent.SAVING_CONTRIBUTION || intent == Intent.SAVING_WITHDRAWAL) && d.goal() != null) {
      if (d.currencyExplicit() && !d.currency().equals(d.goal().currency())) problems.add("currency_mismatch");
      currency = d.goal().currency();
    }
    if (intent == Intent.UNKNOWN && problems.isEmpty()) problems.add("unknown");
    if (!problems.isEmpty()) {
      String key = problems.getFirst();
      String msg = key.equals("goal") ? text.t(c.lang(), "parse.goal", goalNames(c)) : text.t(c.lang(), "parse." + key);
      reply(c, msg, home(c));
      return;
    }
    Permission needed =
        switch (intent) {
          case TRANSFER -> TRANSFERS;
          case SAVING_CONTRIBUTION, SAVING_WITHDRAWAL -> MANAGE_SAVINGS;
          default -> RECORD_TRANSACTIONS;
        };
    if (!store.allowed(c.a().id(), needed)) {
      reply(c, text.t(c.lang(), "perm.denied"), webButton(c, "/settings"));
      return;
    }
    ObjectNode data = store.node();
    data.put("intent", intent.name());
    data.put("amount", d.amount().toPlainString());
    data.put("currency", currency);
    data.put("date", d.date().toString());
    data.put("title", d.description());
    if (d.rate() != null) data.put("rate", d.rate().toPlainString());
    if (d.fee() != null) data.put("fee", d.fee().toPlainString());
    if (d.category() != null) data.put("category", d.category().id().toString());
    if (d.goal() != null) data.put("goal", d.goal().id().toString());
    var wallet = d.wallet();
    if (wallet == null || !wallet.currency().equals(currency))
      wallet = intent == Intent.TRANSFER ? d.wallet() : walletFor(c, context, currency, intent);
    if (wallet != null) data.put("wallet", wallet.id().toString());
    if (d.destination() != null) data.put("destination", d.destination().id().toString());
    var p = store.createPending(c.a(), intent.name(), data);
    // A wallet in the amount's currency is required; ask when it is not obvious.
    if (wallet == null || d.problems().contains("ambiguous_wallet")) {
      chooseWallet(c, p, false);
      return;
    }
    preview(c, p, false);
  }

  private TransactionTextParser.Wallet walletFor(Ctx c, Context ctx, String currency, Intent intent) {
    UUID preferred = intent == Intent.INCOME && c.a().incomeWallet() != null ? c.a().incomeWallet() : null;
    if (preferred != null)
      for (var w : ctx.wallets()) if (w.id().equals(preferred) && w.currency().equals(currency)) return w;
    var same = ctx.wallets().stream().filter(w -> w.currency().equals(currency)).toList();
    var def = defaultWallet(c, currency, ctx.wallets());
    if (def != null) return def;
    return same.size() == 1 ? same.getFirst() : null;
  }

  private String walletName(UUID id) {
    if (id == null) return null;
    return db.rows("select name from wallets where id=:id", "id", id).stream().map(r -> (String) r.get("name")).findFirst().orElse(null);
  }

  private String categoryName(UUID id) {
    if (id == null) return null;
    return db.rows("select name from categories where id=:id", "id", id).stream().map(r -> (String) r.get("name")).findFirst().orElse(null);
  }

  private static UUID uuid(ObjectNode d, String field) {
    return d.hasNonNull(field) ? UUID.fromString(d.get(field).asText()) : null;
  }

  /** Renders a draft with its action buttons; {@code edit} replaces the previous message. */
  private void preview(Ctx c, Pending p, boolean edit) {
    var d = p.data();
    String l = c.lang(), cur = d.path("currency").asText();
    var sb = new StringBuilder();
    String intent = p.type();
    LocalDate date = d.has("date") ? LocalDate.parse(d.get("date").asText()) : null;
    LocalDate today = db.today(c.a().userId());
    String none = text.t(l, "field.none");
    switch (intent) {
      case "EXPENSE", "INCOME" -> {
        sb.append(text.t(l, intent.equals("INCOME") ? "draft.income" : "draft.expense")).append("\n\n");
        line(sb, text.t(l, "field.amount"), text.money(d.get("amount").asText(), cur, false, l));
        line(sb, text.t(l, "field.category"), html(Objects.requireNonNullElse(categoryName(uuid(d, "category")), none)));
        line(sb, text.t(l, "field.wallet"), html(Objects.requireNonNullElse(walletName(uuid(d, "wallet")), none)));
        line(sb, text.t(l, "field.date"), text.date(date, today, l));
        if (!d.path("title").asText().isBlank()) line(sb, text.t(l, "field.description"), html(d.get("title").asText()));
      }
      case "TRANSFER" -> {
        sb.append(text.t(l, "draft.transfer")).append("\n\n");
        line(sb, text.t(l, "field.from"), html(Objects.requireNonNullElse(walletName(uuid(d, "wallet")), none)));
        line(sb, text.t(l, "field.to"), html(Objects.requireNonNullElse(walletName(uuid(d, "destination")), none)));
        line(sb, text.t(l, "field.amount"), text.money(d.get("amount").asText(), cur, false, l));
        line(sb, text.t(l, "field.fee"), text.money(d.path("fee").asText("0"), cur, false, l));
        if (d.has("rate")) line(sb, text.t(l, "field.rate"), html(d.get("rate").asText()));
        line(sb, text.t(l, "field.date"), text.date(date, today, l));
        sb.append('\n').append(text.t(l, "draft.transfer.note")).append('\n');
      }
      case "SAVING_CONTRIBUTION", "SAVING_WITHDRAWAL" -> {
        sb.append(text.t(l, intent.equals("SAVING_CONTRIBUTION") ? "draft.save" : "draft.withdraw")).append("\n\n");
        var goal = db.row("select name from saving_goals where id=:id", "id", uuid(d, "goal"));
        line(sb, text.t(l, "field.goal"), html(goal.get("name")));
        line(sb, text.t(l, "field.amount"), text.money(d.get("amount").asText(), cur, false, l));
        line(sb, text.t(l, "field.wallet"), html(Objects.requireNonNullElse(walletName(uuid(d, "wallet")), none)));
        if (intent.equals("SAVING_CONTRIBUTION")) sb.append('\n').append(text.t(l, "draft.save.note")).append('\n');
      }
      case "DELETE" -> {
        sb.append(text.t(l, "draft.delete")).append("\n\n");
        sb.append(html(d.path("label").asText())).append("\n\n").append(text.t(l, "draft.delete.note")).append('\n');
      }
      case "BILL" -> {
        sb.append(text.t(l, "draft.bill")).append("\n\n").append(html(d.path("label").asText())).append('\n');
      }
      default -> {}
    }
    sb.append('\n').append(text.t(l, "draft.confirm"));
    var kb = confirmKeyboard(c, p, intent.equals("EXPENSE") || intent.equals("INCOME"));
    if (edit) out.edit(c.a().id(), c.chat(), c.messageId(), sb.toString(), kb);
    else out.message(c.a().id(), c.chat(), sb.toString(), kb);
  }

  private static void line(StringBuilder sb, String label, String value) {
    sb.append(label).append(": <b>").append(value).append("</b>\n");
  }

  private Map<String, Object> confirmKeyboard(Ctx c, Pending p, boolean editable) {
    String l = c.lang();
    var rows = new ArrayList<List<Map<String, Object>>>();
    rows.add(List.of(button(text.t(l, "btn.confirm"), "c:" + p.code() + ":" + p.version()), button(text.t(l, "btn.cancel"), "x:" + p.code())));
    if (editable) {
      rows.add(List.of(button(text.t(l, "btn.wallet"), "w:" + p.code()), button(text.t(l, "btn.category"), "k:" + p.code())));
      rows.add(List.of(button(text.t(l, "btn.date"), "d:" + p.code())));
    } else if (p.type().startsWith("SAVING")) rows.add(List.of(button(text.t(l, "btn.wallet"), "w:" + p.code())));
    return keyboard(rows);
  }

  private void chooseWallet(Ctx c, Pending p, boolean edit) {
    String cur = p.data().path("currency").asText();
    var wallets = walletChoices(c, cur);
    if (wallets.isEmpty()) {
      reply(c, text.t(c.lang(), "parse.currency_mismatch"), webButton(c, "/wallets"));
      return;
    }
    var rows = new ArrayList<List<Map<String, Object>>>();
    for (int i = 0; i < wallets.size(); i++)
      rows.add(List.of(button("💳 " + wallets.get(i).get("name"), "pw:" + p.code() + ":" + i)));
    rows.add(List.of(button(text.t(c.lang(), "btn.cancel"), "x:" + p.code())));
    if (edit) out.edit(c.a().id(), c.chat(), c.messageId(), text.t(c.lang(), "ask.choose.wallet"), keyboard(rows));
    else out.message(c.a().id(), c.chat(), text.t(c.lang(), "ask.choose.wallet"), keyboard(rows));
  }

  private List<Map<String, Object>> walletChoices(Ctx c, String currency) {
    return db.rows(
        "select id,name from wallets where user_id=:u and not archived and currency=:c order by position,created_at limit 12",
        "u",
        c.a().userId(),
        "c",
        currency);
  }

  private List<Map<String, Object>> categoryChoices(Ctx c, String type) {
    return db.rows(
        "select id,name from categories where user_id=:u and not archived and type=:t order by favorite desc,name limit 24",
        "u",
        c.a().userId(),
        "t",
        type);
  }

  // ================================================================== callbacks

  private void callback(Ctx c, String data) {
    String[] part = data.split(":");
    switch (part[0]) {
      case "m" -> { if (part.length == 2) menuItem(c, part[1]); }
      case "hs" -> {
        if (part.length!=3 || c.a().privacy() || !store.allowed(c.a().id(),VIEW_SUMMARIES)) return;
        var active=store.conversation(c.a().id());
        if (active.isEmpty() || !"HEALTH_SIMULATION".equals(active.get().get("conversation_type"))
            || !store.state(active.get()).path("nonce").asText().equals(part[1])
            || !List.of("income","expenses","emergency","debt","purchase").contains(part[2])) {
          reply(c,text.t(c.lang(),"health.expired"),home(c));
          return;
        }
        var state=store.node().put("scenario",part[2]).put("nonce",part[1]);
        store.startConversation(c.a().id(),"HEALTH_SIMULATION","AMOUNT",state);
        show(c,text.t(c.lang(),"health.amount",text.t(c.lang(),"health.scenario."+part[2])),
            keyboard(List.of(button(text.t(c.lang(),"btn.home"),"m:health"))));
      }
      case "hn" -> {
        if (part.length!=3 || !Set.of("weekly","monthly").contains(part[1])
            || !Set.of("on","off").contains(part[2]) || !store.allowed(c.a().id(),VIEW_SUMMARIES)
            || !store.allowed(c.a().id(),RECEIVE_REPORTS)) return;
        actor.run(c.a().userId(),()->health.notification(c.a().userId(),part[1].equals("weekly"),part[2].equals("on")));
        financialHealth(c,"healthnotifications");
      }
      case "lang" -> {
        db.run("update telegram_preferences set language=:l,updated_at=now() where telegram_account_id=:a", "l", part[1].equals("km") ? "km" : "en", "a", c.a().id());
        var a = store.byTelegramUser(c.a().telegramUserId()).orElseThrow();
        reply(new Ctx(a, c.chat(), c.messageId(), a.language(), null), text.t(a.language(), "lang.set"), home(new Ctx(a, c.chat(), null, a.language(), null)));
      }
      case "priv" -> privacy(c, part[1].equals("1"));
      case "cur" -> {
        String cur = part[1].equals("KHR") ? "KHR" : "USD";
        db.run("update user_preferences set currency=:c where user_id=:u", "c", cur, "u", c.a().userId());
        reply(c, text.t(c.lang(), "currency.set", cur), home(c));
      }
      case "tx" -> transactions(c, part[1], Integer.parseInt(part[2]), state(c).path("search").asText(null));
      case "rp" -> report(c, YearMonth.parse(part[1]), true);
      case "dw" -> {
        var list = state(c).path("wallets");
        int i = Integer.parseInt(part[1]);
        if (i < list.size()) {
          db.run("update telegram_preferences set default_expense_wallet_id=:w,updated_at=now() where telegram_account_id=:a", "w", UUID.fromString(list.get(i).asText()), "a", c.a().id());
          reply(c, text.t(c.lang(), "defaultwallet.set", walletName(UUID.fromString(list.get(i).asText()))), home(c));
        }
      }
      case "dl", "bp", "bs" -> listChoice(c, part[0], Integer.parseInt(part[1]));
      default -> draftCallback(c, part);
    }
  }

  private void menuItem(Ctx c, String item) {
    switch (item) {
      case "home" -> menu(c);
      case "help" -> help(c);
      case "expense" -> command(c, "/expense");
      case "income" -> command(c, "/income");
      default -> command(c, "/" + item);
    }
  }

  private ObjectNode state(Ctx c) {
    return store.conversation(c.a().id()).map(store::state).orElse(store.node());
  }

  private void draftCallback(Ctx c, String[] part) {
    if (part.length < 2) return;
    var found = store.pending(c.a().id(), part[1], false);
    if (found.isEmpty() || found.get().expired() || !found.get().status().equals("PENDING")) {
      if (found.isPresent() && found.get().status().equals("COMPLETED") && part[0].equals("c"))
        reply(c, text.t(c.lang(), "draft.done.already"), home(c));
      else reply(c, text.t(c.lang(), "draft.expired"), home(c));
      return;
    }
    var p = found.get();
    var data = p.data().deepCopy();
    switch (part[0]) {
      case "x" -> {
        store.finishPending(p.id(), "CANCELLED", null);
        show(c, text.t(c.lang(), "draft.cancelled"), home(c));
      }
      case "w" -> chooseWallet(c, p, true);
      case "k" -> {
        var cats = categoryChoices(c, p.type());
        var rows = new ArrayList<List<Map<String, Object>>>();
        for (int i = 0; i < cats.size(); i += 2) {
          var row = new ArrayList<Map<String, Object>>();
          row.add(button(cats.get(i).get("name").toString(), "pk:" + p.code() + ":" + i));
          if (i + 1 < cats.size()) row.add(button(cats.get(i + 1).get("name").toString(), "pk:" + p.code() + ":" + (i + 1)));
          rows.add(row);
        }
        out.edit(c.a().id(), c.chat(), c.messageId(), text.t(c.lang(), "ask.choose.category"), keyboard(rows));
      }
      case "d" ->
          out.edit(
              c.a().id(),
              c.chat(),
              c.messageId(),
              text.t(c.lang(), "ask.choose.date"),
              keyboard(
                  List.of(
                      button(text.t(c.lang(), "btn.today"), "pd:" + p.code() + ":0"),
                      button(text.t(c.lang(), "btn.yesterday"), "pd:" + p.code() + ":1"),
                      button(text.t(c.lang(), "btn.twodays"), "pd:" + p.code() + ":2"))));
      case "pw" -> {
        var list = walletChoices(c, data.path("currency").asText());
        int i = Integer.parseInt(part[2]);
        if (i >= list.size()) return;
        data.put("wallet", list.get(i).get("id").toString());
        refreshed(c, p, data);
      }
      case "pk" -> {
        var list = categoryChoices(c, p.type());
        int i = Integer.parseInt(part[2]);
        if (i >= list.size()) return;
        data.put("category", list.get(i).get("id").toString());
        if (data.path("title").asText().isBlank()) data.put("title", list.get(i).get("name").toString());
        refreshed(c, p, data);
      }
      case "pd" -> {
        int days = Math.min(2, Math.max(0, Integer.parseInt(part[2])));
        data.put("date", db.today(c.a().userId()).minusDays(days).toString());
        refreshed(c, p, data);
      }
      case "c" -> confirm(c, p, part.length > 2 ? Integer.parseInt(part[2]) : -1);
      default -> {}
    }
  }

  /** A changed draft gets a new version: older Confirm buttons no longer work. */
  private void refreshed(Ctx c, Pending p, ObjectNode data) {
    store.updatePending(p, data);
    preview(c, store.pending(c.a().id(), p.code(), false).orElseThrow(), true);
  }

  // ================================================================== confirmation

  /**
   * Runs the confirmed action once. The draft row is locked, its status, owner, expiry and version
   * are rechecked, the existing service runs under the draft's idempotency key, and the draft is
   * marked completed in the same database transaction.
   */
  private void confirm(Ctx c, Pending stale, int version) {
    UUID user = c.a().userId();
    String[] resultKey = {null};
    UUID[] result = {null};
    try {
      tx.executeWithoutResult(
          status -> {
            var p = store.pending(c.a().id(), stale.code(), true).orElseThrow();
            if (p.status().equals("COMPLETED")) {
              resultKey[0] = "draft.done.already";
              return;
            }
            if (!p.status().equals("PENDING") || p.expired()) {
              resultKey[0] = "draft.expired";
              return;
            }
            if (version != p.version()) {
              resultKey[0] = "draft.outdated";
              return;
            }
            result[0] =
                actor.as(
                    user,
                    () -> {
                      UUID r = execute(c, p);
                      // Open web pages refresh after commit, also for actions without a ledger posting.
                      db.changed(user, "TELEGRAM_" + p.type(), r);
                      return r;
                    });
            store.finishPending(p.id(), "COMPLETED", result[0]);
          });
    } catch (ResponseStatusException ex) {
      show(c, text.t(c.lang(), "fail", Objects.toString(ex.getReason(), "")), home(c));
      return;
    } catch (RuntimeException ex) {
      show(c, text.t(c.lang(), "fail.generic"), home(c));
      return;
    }
    if (resultKey[0] != null) {
      reply(c, text.t(c.lang(), resultKey[0]), home(c));
      return;
    }
    success(c, stale);
  }

  private UUID execute(Ctx c, Pending p) {
    UUID user = c.a().userId();
    var d = p.data();
    Permission needed =
        switch (p.type()) {
          case "TRANSFER" -> TRANSFERS;
          case "SAVING_CONTRIBUTION", "SAVING_WITHDRAWAL" -> MANAGE_SAVINGS;
          case "DELETE" -> d.path("undo").asBoolean(false) ? RECORD_TRANSACTIONS : DELETE_TRANSACTIONS;
          case "UNLINK" -> null;
          default -> RECORD_TRANSACTIONS;
        };
    if (needed != null && !store.allowed(c.a().id(), needed))
      throw new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, text.t(c.lang(), "perm.denied"));
    return switch (p.type()) {
      case "EXPENSE", "INCOME" -> {
        if (!d.hasNonNull("category"))
          throw new ResponseStatusException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, text.t(c.lang(), "need.category"));
        String title = d.path("title").asText();
        if (title.isBlank()) title = categoryName(uuid(d, "category"));
        yield ledger.post(
            user,
            new Ledger.Entry(p.type(), title, new BigDecimal(d.get("amount").asText()), uuid(d, "wallet"), null, uuid(d, "category"), LocalDate.parse(d.get("date").asText()), null, null, null, List.of(), null),
            p.idempotencyKey());
      }
      case "TRANSFER" ->
          ledger.post(
              user,
              new Ledger.Entry(
                  "TRANSFER", "Wallet transfer", new BigDecimal(d.get("amount").asText()), uuid(d, "wallet"), uuid(d, "destination"), null,
                  LocalDate.parse(d.get("date").asText()), null, d.has("rate") ? new BigDecimal(d.get("rate").asText()) : null,
                  d.has("fee") ? new BigDecimal(d.get("fee").asText()) : null, List.of(), null),
              p.idempotencyKey());
      case "SAVING_CONTRIBUTION", "SAVING_WITHDRAWAL" -> {
        var allocation = new Savings.Allocation(uuid(d, "wallet"), new BigDecimal(d.get("amount").asText()));
        if (p.type().equals("SAVING_CONTRIBUTION")) savings.add(uuid(d, "goal"), allocation, p.idempotencyKey());
        else savings.release(uuid(d, "goal"), allocation, p.idempotencyKey());
        yield uuid(d, "goal");
      }
      case "DELETE" -> {
        ledger.delete(user, uuid(d, "transaction"));
        yield uuid(d, "transaction");
      }
      case "BILL" -> (UUID) recurrence.confirm(user, uuid(d, "occurrence")).get("id");
      case "UNLINK" -> {
        links.disconnect(user, "TELEGRAM");
        yield null;
      }
      default -> throw new IllegalStateException("Unknown action");
    };
  }

  private void success(Ctx c, Pending p) {
    String l = c.lang();
    var d = p.data();
    UUID user = c.a().userId();
    var sb = new StringBuilder();
    var buttons = new ArrayList<List<Map<String, Object>>>();
    switch (p.type()) {
      case "EXPENSE", "INCOME" -> {
        boolean income = p.type().equals("INCOME");
        String cur = d.get("currency").asText();
        sb.append(text.t(l, income ? "ok.income" : "ok.expense")).append("\n\n");
        line(sb, text.t(l, "field.amount"), text.money(d.get("amount").asText(), cur, false, l));
        line(sb, text.t(l, "field.category"), html(Objects.toString(categoryName(uuid(d, "category")), "")));
        line(sb, text.t(l, "field.wallet"), html(Objects.toString(walletName(uuid(d, "wallet")), "")));
        var bal = db.row("select balance,currency from wallet_balances where id=:id", "id", uuid(d, "wallet"));
        boolean hide = c.a().privacy();
        sb.append('\n').append(text.t(l, "ok.balance", TelegramText.safe(text.money(bal.get("balance"), (String) bal.get("currency"), hide, l)))).append('\n');
        var today = db.today(user);
        var period = income ? monthPeriod(c, YearMonth.from(today)) : new Reports.Period(user, today, today, cur, null);
        var totals = reports.totals(period);
        sb.append(text.t(l, income ? "ok.month.income" : "ok.today.expenses", TelegramText.safe(text.money(totals.get(income ? "income" : "expenses"), cur, hide, l))));
        buttons.add(List.of(button(text.t(l, income ? "btn.another.income" : "btn.another.expense"), income ? "m:income" : "m:expense"), button(text.t(l, "btn.undo"), "m:undo")));
        buttons.add(List.of(button(text.t(l, "btn.view.transactions"), "m:transactions"), button(text.t(l, "btn.home"), "m:home")));
      }
      case "TRANSFER" -> sb.append(text.t(l, "ok.transfer"));
      case "SAVING_CONTRIBUTION" -> sb.append(text.t(l, "ok.save"));
      case "SAVING_WITHDRAWAL" -> sb.append(text.t(l, "ok.withdraw"));
      case "DELETE" -> sb.append(text.t(l, "ok.delete"));
      case "BILL" -> sb.append(text.t(l, "ok.bill"));
      case "UNLINK" -> {
        show(c, text.t(l, "unlink.done") + "\n\n" + text.t(l, "privacy.note"), null);
        return;
      }
      default -> {}
    }
    if (buttons.isEmpty()) buttons.add(List.of(button(text.t(l, "btn.home"), "m:home")));
    show(c, sb.toString(), keyboard(buttons));
  }

  // ================================================================== lists and reports

  private void transactions(Ctx c, String kind, int page, String search) {
    UUID u = c.a().userId();
    LocalDate today = db.today(u);
    var q = new HashMap<String, String>();
    q.put("size", "8");
    q.put("page", String.valueOf(page));
    q.put("status", "POSTED");
    String title = text.t(c.lang(), "tx.recent");
    switch (kind) {
      case "today" -> {
        q.put("from", today.toString());
        q.put("to", today.toString());
        title = text.t(c.lang(), "tx.today");
      }
      case "yesterday" -> {
        q.put("from", today.minusDays(1).toString());
        q.put("to", today.minusDays(1).toString());
        title = text.t(c.lang(), "tx.yesterday");
      }
      case "search" -> {
        q.put("search", search == null ? "" : search);
        title = text.t(c.lang(), "tx.search", search);
        var s = store.node();
        s.put("search", search);
        store.startConversation(c.a().id(), "LIST", "BROWSING", s);
      }
      default -> {}
    }
    var result = actor.as(u, () -> transactionsService().find(u, q, null, false));
    @SuppressWarnings("unchecked")
    var items = (List<Map<String, Object>>) result.get("items");
    long total = ((Number) result.get("total")).longValue();
    var sb = new StringBuilder(text.t(c.lang(), "tx.title", title)).append("\n\n");
    if (items.isEmpty()) sb.append(text.t(c.lang(), "tx.empty"));
    String lastDate = null;
    for (var r : items) {
      String day = r.get("transaction_date").toString();
      if (!day.equals(lastDate)) {
        sb.append("<b>").append(text.date(LocalDate.parse(day), today, c.lang())).append("</b>\n");
        lastDate = day;
      }
      sb.append(icon(r)).append(' ').append(html(r.get("title"))).append(" — ").append(text.money(r.get("amount"), (String) r.get("currency"), c.a().privacy(), c.lang()));
      if ("TELEGRAM".equals(r.get("source"))) sb.append(" ·✈️");
      sb.append('\n');
    }
    var nav = new ArrayList<Map<String, Object>>();
    if (page > 0) nav.add(button(text.t(c.lang(), "btn.prev"), "tx:" + kind + ":" + (page - 1)));
    if ((long) (page + 1) * 8 < total) nav.add(button(text.t(c.lang(), "btn.next"), "tx:" + kind + ":" + (page + 1)));
    var rows = new ArrayList<List<Map<String, Object>>>();
    if (!nav.isEmpty()) rows.add(nav);
    rows.add(List.of(link(text.t(c.lang(), "btn.web"), props.baseUrl + "/transactions"), button(text.t(c.lang(), "btn.home"), "m:home")));
    if (page > 0 && c.callbackId() != null) show(c, sb.toString(), keyboard(rows));
    else reply(c, sb.toString(), keyboard(rows));
  }

  private com.finora.transaction.Transactions transactionsService;

  @org.springframework.beans.factory.annotation.Autowired
  void setTransactions(@org.springframework.context.annotation.Lazy com.finora.transaction.Transactions t) {
    this.transactionsService = t;
  }

  private com.finora.transaction.Transactions transactionsService() {
    return transactionsService;
  }

  private static String icon(Map<String, Object> r) {
    return switch (String.valueOf(r.get("type"))) {
      case "INCOME" -> "💰";
      case "TRANSFER" -> "🔄";
      case "REFUND" -> "↩️";
      case "OPENING", "ADJUSTMENT" -> "⚖️";
      default -> "💸";
    };
  }

  private void chooseTransaction(Ctx c, String purpose) {
    var rows =
        db.rows(
            "select id,title,amount,currency,transaction_date,type from transactions where user_id=:u and status='POSTED' and type<>'FEE' order by transaction_date desc,created_at desc limit 6",
            "u",
            c.a().userId());
    if (rows.isEmpty()) {
      reply(c, text.t(c.lang(), "tx.empty"), home(c));
      return;
    }
    var kb = new ArrayList<List<Map<String, Object>>>();
    var ids = store.node().putArray("ids");
    for (int i = 0; i < rows.size(); i++) {
      var r = rows.get(i);
      String label = icon(r) + " " + r.get("title") + " — " + text.money(r.get("amount"), (String) r.get("currency"), false, c.lang());
      if (label.length() > 60) label = label.substring(0, 60);
      if (purpose.equals("edit")) kb.add(List.of(link(label, props.baseUrl + "/transactions?id=" + r.get("id"))));
      else kb.add(List.of(button(label, "dl:" + i)));
      ids.add(r.get("id").toString());
    }
    var state = store.node();
    state.set("ids", ids);
    store.startConversation(c.a().id(), "DELETE", "CHOOSING", state);
    kb.add(List.of(button(text.t(c.lang(), "btn.home"), "m:home")));
    reply(c, purpose.equals("edit") ? "✏️ Finora Web" : text.t(c.lang(), "ask.choose.delete"), keyboard(kb));
  }

  private void listChoice(Ctx c, String kind, int index) {
    var ids = state(c).path("ids");
    if (index >= ids.size()) {
      reply(c, text.t(c.lang(), "draft.expired"), home(c));
      return;
    }
    UUID id = UUID.fromString(ids.get(index).asText());
    switch (kind) {
      case "dl" -> {
        var t = db.row("select title,amount,currency,transaction_date from transactions where user_id=:u and id=:id", "u", c.a().userId(), "id", id);
        var data = store.node();
        data.put("transaction", id.toString());
        data.put("label", t.get("title") + " — " + text.money(t.get("amount"), (String) t.get("currency"), false, c.lang()) + " · " + t.get("transaction_date"));
        preview(c, store.createPending(c.a(), "DELETE", data), false);
      }
      case "bp" -> {
        if (!store.allowed(c.a().id(), RECORD_TRANSACTIONS)) {
          reply(c, text.t(c.lang(), "perm.denied"), home(c));
          return;
        }
        var o = db.row("select o.title,o.amount,o.scheduled_date,w.currency from recurring_occurrences o join wallets w on w.id=o.wallet_id where o.user_id=:u and o.id=:id", "u", c.a().userId(), "id", id);
        var data = store.node();
        data.put("occurrence", id.toString());
        data.put("label", o.get("title") + " — " + text.money(o.get("amount"), (String) o.get("currency"), false, c.lang()) + " · " + o.get("scheduled_date"));
        preview(c, store.createPending(c.a(), "BILL", data), false);
      }
      case "bs" -> {
        if (!store.allowed(c.a().id(), MANAGE_RECURRING)) {
          reply(c, text.t(c.lang(), "perm.denied"), webButton(c, "/settings"));
          return;
        }
        actor.run(c.a().userId(), () -> recurring.skip(id));
        reply(c, "⏭ OK", home(c));
      }
      default -> {}
    }
  }

  private void undo(Ctx c) {
    var rows =
        db.rows(
            "select id,title,amount,currency,transaction_date from transactions where user_id=:u and source='TELEGRAM' and status='POSTED'"
                + " and type in ('INCOME','EXPENSE','TRANSFER') and created_at>now()-interval '24 hours' order by created_at desc limit 1",
            "u",
            c.a().userId());
    if (rows.isEmpty()) {
      reply(c, text.t(c.lang(), "undo.none"), home(c));
      return;
    }
    var t = rows.getFirst();
    var data = store.node();
    data.put("transaction", t.get("id").toString());
    data.put("undo", true);
    data.put("label", t.get("title") + " — " + text.money(t.get("amount"), (String) t.get("currency"), false, c.lang()));
    preview(c, store.createPending(c.a(), "DELETE", data), false);
  }

  private void wallets(Ctx c) {
    UUID u = c.a().userId();
    var rows = db.rows("select * from wallet_balances where user_id=:u and not archived order by position,created_at", "u", u);
    boolean hide = c.a().privacy();
    var sb = new StringBuilder(text.t(c.lang(), "wallets.title")).append("\n\n");
    if (rows.isEmpty()) sb.append(text.t(c.lang(), "wallets.empty"));
    for (var w : rows) {
      sb.append("BANK_ACCOUNT".equals(w.get("type")) ? "🏦 " : "💵 ").append("<b>").append(html(w.get("name"))).append("</b>\n");
      sb.append(text.money(w.get("balance"), (String) w.get("currency"), hide, c.lang()));
      if (((BigDecimal) w.get("reserved")).signum() > 0)
        sb.append(" · ").append(text.t(c.lang(), "wallets.reserved", TelegramText.safe(text.money(w.get("reserved"), (String) w.get("currency"), hide, c.lang()))));
      sb.append("\n\n");
    }
    var s = summary(c, monthPeriod(c, YearMonth.now(zone(c))));
    sb.append(text.t(c.lang(), "wallets.total", TelegramText.safe(text.money(s.get("balance"), (String) s.get("currency"), hide, c.lang()))));
    reply(c, sb.toString(), keyboard(List.of(button(text.t(c.lang(), "btn.transfer"), "m:transfer"), link(text.t(c.lang(), "btn.web"), props.baseUrl + "/wallets")), List.of(button(text.t(c.lang(), "btn.home"), "m:home"))));
  }

  private void defaultWallet(Ctx c) {
    var rows = db.rows("select id,name,currency from wallets where user_id=:u and not archived order by position,created_at limit 12", "u", c.a().userId());
    var ids = store.node().putArray("wallets");
    var kb = new ArrayList<List<Map<String, Object>>>();
    for (int i = 0; i < rows.size(); i++) {
      ids.add(rows.get(i).get("id").toString());
      kb.add(List.of(button("💳 " + rows.get(i).get("name") + " · " + rows.get(i).get("currency"), "dw:" + i)));
    }
    var state = store.node();
    state.set("wallets", ids);
    store.startConversation(c.a().id(), "DEFAULT_WALLET", "CHOOSING", state);
    reply(c, text.t(c.lang(), "defaultwallet.ask"), keyboard(kb));
  }

  private void categories(Ctx c) {
    var rows = db.rows("select name,type from categories where user_id=:u and not archived order by type,favorite desc,name", "u", c.a().userId());
    var sb = new StringBuilder(text.t(c.lang(), "categories.title")).append("\n\n");
    String last = null;
    for (var r : rows) {
      if (!r.get("type").equals(last)) {
        sb.append("\n<b>").append(r.get("type").equals("INCOME") ? "💰" : "💸").append("</b> ");
        last = (String) r.get("type");
      }
      sb.append(html(r.get("name"))).append(" · ");
    }
    reply(c, sb.toString(), home(c));
  }

  private String goalNames(Ctx c) {
    var names = db.rows("select name from saving_goals where user_id=:u and status='ACTIVE' order by priority,target_date", "u", c.a().userId()).stream().map(r -> (String) r.get("name")).toList();
    return names.isEmpty() ? "—" : String.join(", ", names);
  }

  private void goals(Ctx c) {
    var rows = actor.as(c.a().userId(), savings::list);
    boolean hide = c.a().privacy();
    var sb = new StringBuilder(text.t(c.lang(), "goals.title")).append("\n\n");
    if (rows.isEmpty()) sb.append(text.t(c.lang(), "goals.empty"));
    for (var g : rows) {
      if ("CANCELLED".equals(g.get("status"))) continue;
      String cur = (String) g.get("currency");
      var pct = (BigDecimal) g.get("progress");
      sb.append("🎯 <b>").append(html(g.get("name"))).append("</b>").append("COMPLETED".equals(g.get("status")) ? " ✅" : "").append('\n');
      sb.append(text.money(g.get("allocated"), cur, hide, c.lang())).append(" / ").append(text.money(g.get("target_amount"), cur, hide, c.lang())).append('\n');
      sb.append(hide ? "" : TelegramText.bar(pct) + " " + pct.stripTrailingZeros().toPlainString() + "%\n");
      sb.append(text.t(c.lang(), "goals.line", g.get("target_date"), TelegramText.safe(text.money(g.get("required_monthly"), cur, hide, c.lang())))).append("\n\n");
    }
    reply(c, sb.toString(), keyboard(List.of(link(text.t(c.lang(), "btn.web"), props.baseUrl + "/savings"), button(text.t(c.lang(), "btn.home"), "m:home"))));
  }

  private void budgets(Ctx c) {
    UUID u = c.a().userId();
    var rows = db.rows(Budgets.QUERY + " and not b.archived and :d between b.start_date and b.end_date order by b.category_id nulls first,b.name", "u", u, "d", db.today(u));
    boolean hide = c.a().privacy();
    var sb = new StringBuilder(text.t(c.lang(), "budgets.title")).append("\n\n");
    if (rows.isEmpty()) sb.append(text.t(c.lang(), "budgets.empty"));
    for (var b : rows) {
      String cur = (String) b.get("currency");
      var usage = (BigDecimal) b.get("usage");
      sb.append("<b>").append(html(b.get("name"))).append("</b>").append(b.get("category_name") != null ? " · " + html(b.get("category_name")) : "").append('\n');
      sb.append(text.money(b.get("spent"), cur, hide, c.lang())).append(" / ").append(text.money(b.get("amount"), cur, hide, c.lang())).append('\n');
      if (!hide && usage != null) sb.append(TelegramText.bar(usage)).append(' ').append(usage.stripTrailingZeros().toPlainString()).append("%\n");
      boolean warn = usage != null && usage.compareTo((BigDecimal) b.get("threshold")) >= 0;
      sb.append(warn ? "⚠️ " : "✅ ").append(text.t(c.lang(), "budgets.remaining", TelegramText.safe(text.money(b.get("remaining"), cur, hide, c.lang())))).append('\n');
      sb.append(text.t(c.lang(), "budgets.daily", TelegramText.safe(text.money(b.get("daily_limit"), cur, hide, c.lang())))).append("\n\n");
    }
    reply(c, sb.toString(), keyboard(List.of(link(text.t(c.lang(), "btn.web"), props.baseUrl + "/budgets"), button(text.t(c.lang(), "btn.home"), "m:home"))));
  }

  private void safeToSpend(Ctx c) {
    var s = summary(c, monthPeriod(c, YearMonth.now(zone(c))));
    String cur = (String) s.get("currency");
    boolean h = c.a().privacy();
    String l = c.lang();
    reply(
        c,
        text.t(l, "safe.title") + "\n\n"
            + text.t(l, "safe.body",
                TelegramText.safe(text.money(s.get("balance"), cur, h, l)),
                TelegramText.safe(text.money(s.get("reserved"), cur, h, l)),
                TelegramText.safe(text.money(s.get("obligations"), cur, h, l)),
                TelegramText.safe(text.money(s.get("planned"), cur, h, l)),
                TelegramText.safe(text.money(s.get("buffer"), cur, h, l)),
                TelegramText.safe(text.money(s.get("safe_to_spend"), cur, h, l)),
                TelegramText.safe(text.money(s.get("daily"), cur, h, l))),
        home(c));
  }

  /** Monthly report with previous/next navigation (edits the message when navigating). */
  public String reportText(Account a, String lang, Reports.Period p, String title) {
    var s = reports.summary(p);
    String cur = p.currency();
    boolean h = a.privacy();
    var rate = (BigDecimal) s.get("savings_rate");
    var sb = new StringBuilder(text.t(lang, "report.title", title)).append("\n\n");
    sb.append(text.t(lang, "report.body",
        TelegramText.safe(text.money(s.get("income"), cur, h, lang)),
        TelegramText.safe(text.money(s.get("expenses"), cur, h, lang)),
        TelegramText.safe(text.money(s.get("net"), cur, h, lang)),
        TelegramText.safe(text.money(s.get("savings"), cur, h, lang)),
        rate == null || h ? "—" : rate.stripTrailingZeros().toPlainString() + "%"));
    @SuppressWarnings("unchecked")
    var changes = (Map<String, Object>) s.get("changes");
    if (!h && changes.get("expenses") != null) sb.append('\n').append(text.t(lang, "report.vs", changes.get("expenses") + "%"));
    var cats = reports.categories(p);
    if (!cats.isEmpty() && !h) {
      sb.append("\n\n").append(text.t(lang, "report.top")).append('\n');
      var total = (BigDecimal) s.get("expenses");
      for (var cat : cats.subList(0, Math.min(5, cats.size()))) {
        var amount = (BigDecimal) cat.get("amount");
        var pct = total == null || total.signum() == 0 || amount == null ? BigDecimal.ZERO : amount.multiply(BigDecimal.valueOf(100)).divide(total, 0, java.math.RoundingMode.HALF_EVEN);
        sb.append(html(cat.get("name"))).append(": ").append(text.money(amount, cur, false, lang)).append('\n').append(TelegramText.bar(pct)).append('\n');
      }
    }
    return sb.toString();
  }

  private void report(Ctx c, YearMonth month, boolean edit) {
    var body = reportText(c.a(), c.lang(), monthPeriod(c, month), monthName(month, c.lang()));
    var kb = new ArrayList<List<Map<String, Object>>>();
    var nav = new ArrayList<Map<String, Object>>();
    nav.add(button(text.t(c.lang(), "btn.prev"), "rp:" + month.minusMonths(1)));
    if (month.isBefore(YearMonth.now(zone(c)))) nav.add(button(text.t(c.lang(), "btn.next"), "rp:" + month.plusMonths(1)));
    kb.add(nav);
    kb.add(List.of(link(text.t(c.lang(), "btn.analytics"), props.baseUrl + "/analytics"), button(text.t(c.lang(), "btn.home"), "m:home")));
    if (edit) out.edit(c.a().id(), c.chat(), c.messageId(), body, keyboard(kb));
    else reply(c, body, keyboard(kb));
  }

  private void period(Ctx c, String kind) {
    UUID u = c.a().userId();
    LocalDate today = db.today(u);
    String cur = (String) prefs(c).get("currency");
    Reports.Period p;
    String title;
    switch (kind) {
      case "weekly" -> {
        p = new Reports.Period(u, today.minusDays(6), today, cur, null);
        title = text.t(c.lang(), "btn.calendar").replace("📅 ", "") + " · 7d";
      }
      case "yearly" -> {
        p = new Reports.Period(u, today.withDayOfYear(1), today, cur, null);
        title = String.valueOf(today.getYear());
      }
      default -> {
        p = new Reports.Period(u, today.withDayOfMonth(1).minusMonths(5), today, cur, null);
        title = "6M";
      }
    }
    if (kind.equals("cashflow")) {
      var sb = new StringBuilder(text.t(c.lang(), "report.title", text.t(c.lang(), "btn.analytics"))).append("\n\n");
      for (var r : reports.cash(p, false)) {
        sb.append("<b>").append(YearMonth.from(LocalDate.parse(r.get("date").toString())).getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH)).append("</b> ");
        sb.append("📈 ").append(text.money(r.get("income"), cur, c.a().privacy(), c.lang())).append("  📉 ").append(text.money(r.get("expenses"), cur, c.a().privacy(), c.lang())).append('\n');
      }
      reply(c, sb.toString(), home(c));
      return;
    }
    reply(c, reportText(c.a(), c.lang(), p, title), home(c));
  }

  private void spending(Ctx c) {
    report(c, YearMonth.now(zone(c)), false);
  }

  private String healthLabel(Ctx c,String name) {
    var command=COMMANDS.stream().filter(x->x.name().equals(name)).findFirst().orElseThrow();
    return c.lang().equals("km")?command.km():command.en();
  }

  private void financialHealth(Ctx c,String command) {
    var user=c.a().userId();
    var rows=new ArrayList<List<Map<String,Object>>>();
    var body=new StringBuilder("<b>").append(html(healthLabel(c,command))).append("</b>");
    boolean hidden=c.a().privacy();
    if (command.equals("health")) {
      for (String item : List.of("healthscore","healthhistory","healthtips","healthsimulate","emergencyfund","healthachievements","healthreport","healthnotifications"))
        rows.add(List.of(button(healthLabel(c,item),"m:"+item)));
    }
    if(command.equals("healthnotifications")) {
      var preferences=db.rows("select weekly,monthly from financial_health_settings where user_id=:u","u",user);
      if(store.allowed(c.a().id(),RECEIVE_REPORTS)) {
        for(String type:List.of("weekly","monthly")) {
          boolean enabled=!preferences.isEmpty() && Boolean.TRUE.equals(preferences.getFirst().get(type));
          rows.add(List.of(button(text.t(c.lang(),"health.setting."+type+"."+(enabled?"off":"on")),"hn:"+type+":"+(enabled?"off":"on"))));
        }
      }
      body.append("\n").append(text.t(c.lang(),"health.configure"));
    } else if (hidden) {
      body.append("\n").append(text.t(c.lang(),"health.hidden"));
    } else {
      switch (command) {
        case "health","healthscore" -> {
          var score=actor.as(user,()->health.current(user)).path("result");
          body.append("\n").append(score.path("score").asText("—")).append(" / 100 · ")
              .append(html(score.path("status").asText())).append("\n")
              .append(text.t(c.lang(),"health.coverage",score.path("coverage").asText(),score.path("confidence").asText()));
          if(command.equals("healthscore"))
            for(var item:score.path("components"))
              body.append("\n").append(html(item.path("code").asText())).append(" · ")
                  .append(item.path("score").asText("—")).append(" / 100");
        }
        case "healthhistory" -> {
          var history=health.history(user,"DAILY",10);
          if (history.isEmpty()) body.append("\n").append(text.t(c.lang(),"health.empty"));
          for (var item:history)
            body.append("\n").append(item.path("observation").path("end").asText()).append(" · ")
                .append(item.path("result").path("score").asText("—")).append(" / 100");
        }
        case "healthtips" -> {
          var tips=actor.as(user,()->health.recommendations(user));
          if (tips.isEmpty()) body.append("\n").append(text.t(c.lang(),"health.empty"));
          for(var tip:tips) body.append("\n• ").append(html(tip.get("description")));
        }
        case "emergencyfund" -> {
          var result=actor.as(user,()->health.current(user));
          var months=result.path("emergency").path("months");
          body.append("\n").append(text.t(c.lang(),"health.months",
            months.isNumber() || months.isTextual()?months.asText().replaceFirst("(\\.\\d{2})\\d+$","$1"):"—"));
        }
        case "healthachievements" -> {
          var awards=db.rows("select code from financial_health_milestones where user_id=:u order by achieved_at desc","u",user);
          if (awards.isEmpty()) body.append("\n").append(text.t(c.lang(),"health.empty"));
          for(var award:awards) body.append("\n• ").append(html(award.get("code")));
        }
        case "healthreport" -> {
          var reports=health.history(user,"MONTHLY",3);
          if(reports.isEmpty()) body.append("\n").append(text.t(c.lang(),"health.empty"));
          for(var report:reports) {
            var month=report.path("observation").path("end").asText().substring(0,7);
            rows.add(List.of(link(month,props.baseUrl+"/api/v1/financial-health/reports/"+month+"/pdf")));
          }
        }
        case "healthsimulate" -> {
          String nonce=UUID.randomUUID().toString().substring(0,12);
          var state=store.node().put("nonce",nonce).put("scenario","purchase");
          store.startConversation(c.a().id(),"HEALTH_SIMULATION","AMOUNT",state);
          for (String scenario:List.of("income","expenses","emergency","debt","purchase"))
            rows.add(List.of(button(text.t(c.lang(),"health.scenario."+scenario),"hs:"+nonce+":"+scenario)));
          body.append("\n").append(text.t(c.lang(),"health.simulate"));
        }
        default -> throw new IllegalArgumentException("Unknown financial health action");
      }
    }
    rows.add(List.of(link(text.t(c.lang(),"btn.web"),props.baseUrl+"/financial-health")));
    rows.add(List.of(button(text.t(c.lang(),"btn.home"),command.equals("health")?"m:home":"m:health")));
    show(c,body.toString(),keyboard(rows));
  }

  private void simulateHealth(Ctx c,String input,String scenario) {
    if(c.a().privacy() || !store.allowed(c.a().id(),VIEW_SUMMARIES)) {
      reply(c,text.t(c.lang(),"health.hidden"),home(c));
      return;
    }
    try {
      var amount=new java.math.BigDecimal(input);
      Db.require((scenario.equals("debt") || amount.signum()>=0),"Enter a nonnegative amount");
      var hypothetical=new com.finora.financialhealth.HealthService.Scenario(
          scenario.equals("income")?amount:null,scenario.equals("expenses")?amount.negate():null,
          scenario.equals("emergency")?amount:null,scenario.equals("debt")?amount:null,
          scenario.equals("purchase")?amount:null,null,null);
      var result=actor.as(c.a().userId(),()->health.simulate(c.a().userId(),hypothetical));
      var before=(com.finora.financialhealth.HealthService.Assessment) result.get("current");
      var after=(com.finora.financialhealth.HealthService.Assessment) result.get("projected");
      reply(c,text.t(c.lang(),"health.projected",Objects.toString(before.result().score(),"—"),
          Objects.toString(after.result().score(),"—"),before.observation().currency()),home(c));
    } catch (NumberFormatException | ResponseStatusException ex) {
      store.startConversation(c.a().id(),"HEALTH_SIMULATION","AMOUNT",store.node().put("scenario",scenario));
      reply(c,text.t(c.lang(),"health.invalid")+"\n"+text.t(c.lang(),"health.amount",text.t(c.lang(),"health.scenario."+scenario)),home(c));
    }
  }

  private void insights(Ctx c) {
    var list = reports.insights(monthPeriod(c, YearMonth.now(zone(c))));
    var sb = new StringBuilder(text.t(c.lang(), "insights.title")).append("\n\n");
    if (list.isEmpty()) sb.append(text.t(c.lang(), "insights.empty"));
    for (var i : list)
      sb.append("warning".equals(i.get("tone")) ? "⚠️ " : "positive".equals(i.get("tone")) ? "✅ " : "💡 ")
          .append("<b>").append(html(i.get("title"))).append("</b>\n")
          .append(c.a().privacy() ? "" : html(i.get("body")) + "\n").append('\n');
    reply(c, sb.toString(), home(c));
  }

  private void bills(Ctx c, String kind) {
    UUID u = c.a().userId();
    actor.run(u, () -> recurrence.generate(u));
    var rows =
        db.rows(
            """
            select o.id,o.title,o.amount,o.type,o.scheduled_date,w.currency from recurring_occurrences o
            join wallets w on w.id=o.wallet_id join recurring_transactions r on r.id=o.rule_id
            where o.user_id=:u and not r.paused and o.status='PENDING' and o.scheduled_date<=:end %s
            order by o.scheduled_date limit 8
            """.formatted(kind.equals("subscriptions") ? "and o.type='EXPENSE'" : ""),
            "u",
            u,
            "end",
            db.today(u).plusDays(45));
    var sb = new StringBuilder(text.t(c.lang(), "bills.title")).append("\n\n");
    if (rows.isEmpty()) sb.append(text.t(c.lang(), "bills.empty"));
    var kb = new ArrayList<List<Map<String, Object>>>();
    var ids = store.node().putArray("ids");
    LocalDate today = db.today(u);
    for (int i = 0; i < rows.size(); i++) {
      var o = rows.get(i);
      LocalDate day = LocalDate.parse(o.get("scheduled_date").toString());
      boolean income = "INCOME".equals(o.get("type"));
      sb.append(income ? "💰 " : "🧾 ").append(html(o.get("title"))).append(" — ").append(text.money(o.get("amount"), (String) o.get("currency"), c.a().privacy(), c.lang()))
          .append(" · ").append(text.date(day, today, c.lang())).append(income ? " (" + text.t(c.lang(), "bills.expected") + ")" : "").append('\n');
      ids.add(o.get("id").toString());
      if (!day.isAfter(today)) {
        String label = html(o.get("title"));
        kb.add(List.of(button(text.t(c.lang(), "btn.markpaid") + " · " + (label.length() > 24 ? label.substring(0, 24) : label), "bp:" + i), button(text.t(c.lang(), "btn.skip"), "bs:" + i)));
      }
    }
    var state = store.node();
    state.set("ids", ids);
    store.startConversation(c.a().id(), "BILLS", "CHOOSING", state);
    kb.add(List.of(link(text.t(c.lang(), "btn.web"), props.baseUrl + "/recurring"), button(text.t(c.lang(), "btn.home"), "m:home")));
    reply(c, sb.toString(), keyboard(kb));
  }

  private void calendar(Ctx c) {
    UUID u = c.a().userId();
    LocalDate today = db.today(u);
    var rows =
        db.rows(
            """
            select * from (
              select o.scheduled_date date,o.title,o.amount,o.type,w.currency from recurring_occurrences o join wallets w on w.id=o.wallet_id
                join recurring_transactions r on r.id=o.rule_id where o.user_id=:u and not r.paused and o.status='PENDING'
              union all select target_date,name,target_amount,'GOAL',currency from saving_goals where user_id=:u and status='ACTIVE'
            ) e where date between :f and :t order by date limit 15
            """,
            "u", u, "f", today, "t", today.plusDays(14));
    var sb = new StringBuilder(text.t(c.lang(), "calendar.title")).append("\n\n");
    if (rows.isEmpty()) sb.append(text.t(c.lang(), "calendar.empty"));
    String last = null;
    for (var e : rows) {
      String day = e.get("date").toString();
      if (!day.equals(last)) {
        sb.append("\n<b>").append(text.date(LocalDate.parse(day), today, c.lang())).append("</b>\n");
        last = day;
      }
      String type = (String) e.get("type");
      sb.append(type.equals("INCOME") ? "💰 " : type.equals("GOAL") ? "🎯 " : "🧾 ").append(html(e.get("title"))).append(" — ").append(text.money(e.get("amount"), (String) e.get("currency"), c.a().privacy(), c.lang())).append('\n');
    }
    reply(c, sb.toString(), home(c));
  }

  private void notifications(Ctx c) {
    var rows = db.rows("select title,body,created_at from notifications where user_id=:u order by created_at desc limit 6", "u", c.a().userId());
    var sb = new StringBuilder(text.t(c.lang(), "notifications.title")).append("\n\n");
    if (rows.isEmpty()) sb.append(text.t(c.lang(), "notifications.empty"));
    for (var n : rows) sb.append("🔔 <b>").append(html(n.get("title"))).append("</b>\n").append(html(n.get("body"))).append("\n\n");
    reply(c, sb.toString(), home(c));
  }

  private void settings(Ctx c) {
    String l = c.lang();
    reply(
        c,
        text.t(l, "settings.title", l.equals("km") ? "ខ្មែរ" : "English", text.t(l, c.a().privacy() ? "on" : "off"), prefs(c).get("currency")),
        keyboard(
            List.of(button(text.t(l, "btn.lang"), "m:language"), button(text.t(l, c.a().privacy() ? "btn.privacy.off" : "btn.privacy.on"), "priv:" + (c.a().privacy() ? "0" : "1"))),
            List.of(button("💱 USD / KHR", "m:currency"), link(text.t(l, "btn.settings"), props.baseUrl + "/settings")),
            List.of(button(text.t(l, "btn.home"), "m:home"))));
  }

  private void privacy(Ctx c, Boolean on) {
    if (on != null) db.run("update telegram_preferences set privacy_mode=:p,updated_at=now() where telegram_account_id=:a", "p", on, "a", c.a().id());
    boolean now = on != null ? on : c.a().privacy();
    String l = c.lang();
    reply(
        c,
        text.t(l, now ? "privacy.on" : "privacy.off") + "\n\n" + text.t(l, "privacy.note"),
        keyboard(List.of(button(text.t(l, now ? "btn.privacy.off" : "btn.privacy.on"), "priv:" + (now ? "0" : "1"))), List.of(button(text.t(l, "btn.home"), "m:home"))));
  }

  private void account(Ctx c) {
    var r = db.row(
        "select u.full_name,u.username,u.email,a.linked_at from telegram_accounts a join users u on u.id=a.user_id where a.id=:a",
        "a",
        c.a().id());
    reply(c, text.t(c.lang(), "account.info", r.get("full_name"), Objects.toString(r.get("username"), r.get("email").toString()), r.get("linked_at").toString().substring(0, 16)), home(c));
  }

  // ================================================================== shared helpers

  private Map<String, Object> prefs(Ctx c) {
    return db.row("select currency,default_wallet,timezone from user_preferences where user_id=:u", "u", c.a().userId());
  }

  private ZoneId zone(Ctx c) {
    return ZoneId.of((String) prefs(c).get("timezone"));
  }

  private Reports.Period monthPeriod(Ctx c, YearMonth m) {
    return new Reports.Period(c.a().userId(), m.atDay(1), m.atEndOfMonth(), (String) prefs(c).get("currency"), null);
  }

  private Map<String, Object> summary(Ctx c, Reports.Period p) {
    return reports.summary(p);
  }

  private static String monthName(YearMonth m, String lang) {
    return m.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + m.getYear();
  }

  private Map<String, Object> home(Ctx c) {
    return keyboard(List.of(button(text.t(c.lang(), "btn.home"), "m:home")));
  }

  private Map<String, Object> webButton(Ctx c, String path) {
    return keyboard(List.of(link(text.t(c.lang(), "btn.web"), props.baseUrl + path)), List.of(button(text.t(c.lang(), "btn.home"), "m:home")));
  }

  private void reply(Ctx c, String body, Map<String, Object> kb) {
    out.message(c.a() == null ? null : c.a().id(), c.chat(), body, kb);
  }

  /** Navigation: edit the pressed message instead of adding another one. */
  private void show(Ctx c, String body, Map<String, Object> kb) {
    if (c.callbackId() != null && c.messageId() != null) out.edit(c.a().id(), c.chat(), c.messageId(), body, kb);
    else reply(c, body, kb);
  }
}
