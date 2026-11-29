package com.finora.telegram;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.*;

/**
 * Deterministic English/Khmer parser that turns a chat message into a transaction draft. It never
 * guesses silently: anything ambiguous is reported in {@link Draft#problems()} and the bot asks the
 * user. Drafts are always confirmed before anything is recorded.
 */
public final class TransactionTextParser {
  public enum Intent {
    EXPENSE,
    INCOME,
    TRANSFER,
    SAVING_CONTRIBUTION,
    SAVING_WITHDRAWAL,
    BALANCE_QUERY,
    REPORT_QUERY,
    UNKNOWN
  }

  public record Wallet(UUID id, String name, String currency) {}

  public record Category(UUID id, String name, String type) {}

  public record Goal(UUID id, String name, String currency) {}

  public record Context(
      List<Wallet> wallets,
      List<Category> categories,
      List<Goal> goals,
      Map<String, UUID> categoryAliases,
      Map<String, UUID> walletAliases,
      LocalDate today,
      String defaultCurrency) {}

  public record Draft(
      Intent intent,
      BigDecimal amount,
      String currency,
      boolean currencyExplicit,
      Category category,
      Wallet wallet,
      Wallet destination,
      Goal goal,
      LocalDate date,
      String description,
      BigDecimal rate,
      BigDecimal fee,
      List<String> problems) {}

  private TransactionTextParser() {}

  // ------------------------------------------------------------------ vocabulary

  private static final String USD = "(?:\\$|usd|dollars?|ដុល្លារ)";
  private static final String KHR = "(?:៛|khr|riels?|រៀល)";
  private static final Pattern MONEY =
      Pattern.compile(
          "(?<![\\p{L}\\d.,])([+-])?\\s*("
              + USD
              + "|"
              + KHR
              + ")?\\s*(\\d+(?:[.,]\\d+)*)\\s*("
              + USD
              + "|"
              + KHR
              + ")?(?![\\p{L}\\d])",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final Pattern ISO_DATE = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
  private static final Pattern DMY_DATE =
      Pattern.compile("\\b(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?\\b");
  private static final Pattern RATE =
      Pattern.compile("\\b(?:rate|@)\\s*(\\d+(?:\\.\\d+)?)\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern FEE =
      Pattern.compile(
          "\\bfee\\s*" + "(\\$)?\\s*(\\d+(?:\\.\\d+)?)\\s*(\\$|usd|៛|khr)?",
          Pattern.CASE_INSENSITIVE);

  private static final List<String> INCOME_WORDS =
      List.of(
          "salary", "income", "received", "receive", "got paid", "bonus", "overtime", "freelance",
          "interest", "commission", "wage", "ប្រាក់ខែ", "ចំណូល", "បានទទួល", "ប្រាក់រង្វាន់");
  private static final List<String> EXPENSE_WORDS =
      List.of(
          "spent", "spend", "paid", "pay ", "bought", "buy ", "expense", "cost", "ចំណាយ", "ទិញ",
          "បង់");
  private static final List<String> TRANSFER_WORDS = List.of("transfer", "move ", "ផ្ទេរ");
  private static final List<String> SAVE_WORDS = List.of("save ", "saving ", "សន្សំ");
  private static final List<String> WITHDRAW_WORDS = List.of("withdraw", "release", "ដក");

  /** Keyword → default category name (English names seeded for every account). */
  private static final Map<String, String> CATEGORY_WORDS = new LinkedHashMap<>();

  static {
    for (var k :
        List.of(
            "lunch", "dinner", "breakfast", "food", "coffee", "cafe", "meal", "snack", "drink",
            "restaurant", "noodle", "rice", "បាយ", "កាហ្វេ", "អាហារ", "ភេសជ្ជៈ", "ម្ហូប"))
      CATEGORY_WORDS.put(k, "Food & dining");
    for (var k : List.of("fuel", "gas", "petrol", "សាំង")) CATEGORY_WORDS.put(k, "Fuel");
    for (var k :
        List.of("transport", "taxi", "grab", "tuktuk", "tuk tuk", "bus", "passapp", "ដឹកជញ្ជូន"))
      CATEGORY_WORDS.put(k, "Transportation");
    for (var k : List.of("shoes", "shirt", "clothes", "shopping", "market", "ទិញឥវ៉ាន់"))
      CATEGORY_WORDS.put(k, "Shopping");
    for (var k : List.of("internet", "wifi", "អ៊ីនធឺណិត")) CATEGORY_WORDS.put(k, "Internet");
    for (var k : List.of("electricity", "electric", "ភ្លើង")) CATEGORY_WORDS.put(k, "Electricity");
    for (var k : List.of("water bill", "ទឹក")) CATEGORY_WORDS.put(k, "Water");
    for (var k : List.of("rent", "house", "ផ្ទះ")) CATEGORY_WORDS.put(k, "Housing");
    for (var k : List.of("phone", "top-up", "topup", "card", "កាតទូរស័ព្ទ"))
      CATEGORY_WORDS.put(k, "Mobile top-up");
    for (var k : List.of("movie", "cinema", "game", "netflix")) CATEGORY_WORDS.put(k, "Entertainment");
    for (var k : List.of("subscription", "spotify", "youtube premium"))
      CATEGORY_WORDS.put(k, "Subscriptions");
    for (var k : List.of("doctor", "medicine", "hospital", "pharmacy", "ពេទ្យ", "ថ្នាំ"))
      CATEGORY_WORDS.put(k, "Healthcare");
    for (var k : List.of("school", "course", "book", "tuition", "សាលា")) CATEGORY_WORDS.put(k, "Education");
    for (var k : List.of("family", "parents", "mom", "dad", "គ្រួសារ")) CATEGORY_WORDS.put(k, "Family support");
    for (var k : List.of("hotel", "flight", "trip", "travel")) CATEGORY_WORDS.put(k, "Travel");
    for (var k : List.of("salary", "ប្រាក់ខែ", "wage")) CATEGORY_WORDS.put(k, "Salary");
    for (var k : List.of("overtime")) CATEGORY_WORDS.put(k, "Overtime");
    for (var k : List.of("bonus", "ប្រាក់រង្វាន់")) CATEGORY_WORDS.put(k, "Bonus");
    for (var k : List.of("freelance")) CATEGORY_WORDS.put(k, "Freelance");
    for (var k : List.of("interest")) CATEGORY_WORDS.put(k, "Interest");
  }

  // ------------------------------------------------------------------ entry point

  public static Draft parse(String input, Context ctx) {
    List<String> problems = new ArrayList<>();
    String text = normalize(input);
    String lower = text.toLowerCase(Locale.ROOT);

    // Transfer extras: "rate 4100", "fee 1".
    BigDecimal rate = null, fee = null;
    var rm = RATE.matcher(text);
    if (rm.find()) {
      rate = new BigDecimal(rm.group(1));
      text = cut(text, rm.start(), rm.end());
    }
    var fm = FEE.matcher(text);
    if (fm.find()) {
      fee = new BigDecimal(fm.group(2));
      text = cut(text, fm.start(), fm.end());
    }

    // Dates are removed before amounts so "2026-11-29" or "25/11" are not read as money.
    LocalDate date = ctx.today();
    var iso = ISO_DATE.matcher(text);
    if (iso.find()) {
      try {
        date =
            LocalDate.of(
                Integer.parseInt(iso.group(1)),
                Integer.parseInt(iso.group(2)),
                Integer.parseInt(iso.group(3)));
      } catch (java.time.DateTimeException ex) {
        problems.add("date");
      }
      text = cut(text, iso.start(), iso.end());
    } else {
      var dmy = DMY_DATE.matcher(text);
      if (dmy.find()) {
        try {
          int year = dmy.group(3) == null ? ctx.today().getYear() : Integer.parseInt(dmy.group(3));
          date = LocalDate.of(year, Integer.parseInt(dmy.group(2)), Integer.parseInt(dmy.group(1)));
        } catch (java.time.DateTimeException ex) {
          problems.add("date");
        }
        text = cut(text, dmy.start(), dmy.end());
      }
    }
    String l = text.toLowerCase(Locale.ROOT);
    if (containsWord(l, "yesterday") || l.contains("ម្សិលមិញ")) date = ctx.today().minusDays(1);
    if (containsWord(l, "tomorrow") || l.contains("ថ្ងៃស្អែក")) {
      date = ctx.today().plusDays(1);
      problems.add("future");
    }
    if (date.isAfter(ctx.today()) && !problems.contains("future")) problems.add("future");
    text = stripWords(text, "yesterday", "today", "tomorrow", "ម្សិលមិញ", "ថ្ងៃនេះ", "ថ្ងៃស្អែក");

    // Amounts.
    var amounts = new ArrayList<MatchResult>();
    var m = MONEY.matcher(text);
    while (m.find()) amounts.add(m.toMatchResult());
    BigDecimal amount = null;
    String currency = null;
    boolean sign = false;
    if (amounts.size() > 1) problems.add("multiple_amounts");
    if (!amounts.isEmpty()) {
      var a = amounts.getFirst();
      if ("-".equals(a.group(1))) problems.add("negative");
      sign = "+".equals(a.group(1));
      amount = number(a.group(3));
      if (amount == null) problems.add("amount_format");
      else if (amount.signum() <= 0) problems.add("amount_zero");
      String symbol = a.group(2) != null ? a.group(2) : a.group(4);
      if (a.group(2) != null && a.group(4) != null && !currencyOf(a.group(2)).equals(currencyOf(a.group(4))))
        problems.add("currency_conflict");
      currency = symbol == null ? null : currencyOf(symbol);
      text = cut(text, a.start(), a.end());
    }
    boolean currencyExplicit = currency != null;

    // Intent.
    Intent intent;
    boolean transfer = TRANSFER_WORDS.stream().anyMatch(lower::contains);
    boolean save = SAVE_WORDS.stream().anyMatch(w -> (lower + " ").contains(w));
    boolean withdraw = WITHDRAW_WORDS.stream().anyMatch(lower::contains) && lower.contains("goal");
    boolean income = sign || INCOME_WORDS.stream().anyMatch(lower::contains);
    boolean expense = EXPENSE_WORDS.stream().anyMatch(w -> (lower + " ").contains(w));
    if (transfer) intent = Intent.TRANSFER;
    else if (withdraw) intent = Intent.SAVING_WITHDRAWAL;
    else if (save) intent = Intent.SAVING_CONTRIBUTION;
    else if (amount == null && (containsWord(lower, "balance") || lower.contains("សមតុល្យ")))
      intent = Intent.BALANCE_QUERY;
    else if (amount == null
        && (containsWord(lower, "report") || containsWord(lower, "summary") || lower.contains("របាយការណ៍")))
      intent = Intent.REPORT_QUERY;
    else if (amount == null) intent = Intent.UNKNOWN;
    else if (income && expense) {
      intent = Intent.UNKNOWN;
      problems.add("conflicting_intent");
    } else intent = income ? Intent.INCOME : Intent.EXPENSE;
    if (amount == null && intent != Intent.BALANCE_QUERY && intent != Intent.REPORT_QUERY)
      problems.add("missing_amount");

    // Wallets ("ABA", "ACLEDA", aliases); for transfers "X to Y".
    Wallet wallet = null, destination = null;
    if (intent == Intent.TRANSFER) {
      String[] sides = text.split("(?i)\\s(?:to|ទៅ)\\s", 2);
      wallet = uniqueWallet(sides[0], ctx, problems, "source_wallet");
      destination = sides.length > 1 ? uniqueWallet(sides[1], ctx, problems, "destination_wallet") : null;
      if (destination == null && !problems.contains("destination_wallet")) problems.add("destination_wallet");
      if (wallet != null && destination != null && wallet.id().equals(destination.id()))
        problems.add("same_wallet");
    } else {
      var found = walletsIn(text, ctx);
      if (found.size() > 1 && currency != null) {
        final String cur = currency;
        var same = found.stream().filter(w -> w.currency().equals(cur)).toList();
        if (same.size() == 1) found = new ArrayList<>(same);
      }
      if (found.size() > 1) problems.add("ambiguous_wallet");
      else if (found.size() == 1) wallet = found.getFirst();
    }
    if (currency == null) currency = wallet != null ? wallet.currency() : ctx.defaultCurrency();
    if (wallet != null
        && intent != Intent.TRANSFER
        && !wallet.currency().equals(currency))
      problems.add("currency_mismatch");
    if (intent == Intent.TRANSFER && wallet != null && !wallet.currency().equals(currency))
      problems.add("currency_mismatch");
    if (intent == Intent.TRANSFER
        && wallet != null
        && destination != null
        && !wallet.currency().equals(destination.currency())
        && rate == null) problems.add("rate_required");

    // Saving goal ("for wedding fund").
    Goal goal = null;
    if (intent == Intent.SAVING_CONTRIBUTION || intent == Intent.SAVING_WITHDRAWAL) {
      String target = lower.replaceAll(".*\\b(?:for|from|to)\\s+", "").replaceAll("\\bgoal\\b", "").trim();
      var matches =
          ctx.goals().stream()
              .filter(g -> target.contains(g.name().toLowerCase(Locale.ROOT)) || g.name().toLowerCase(Locale.ROOT).contains(target))
              .filter(g -> !target.isBlank())
              .toList();
      if (matches.size() == 1) goal = matches.getFirst();
      else problems.add(matches.isEmpty() ? "goal" : "ambiguous_goal");
    }

    // Category.
    Category category = null;
    if (intent == Intent.EXPENSE || intent == Intent.INCOME)
      category = category(lower, intent == Intent.INCOME ? "INCOME" : "EXPENSE", ctx);

    String description = describe(text, ctx, intent);
    if (description.isBlank() && category != null) description = category.name();
    return new Draft(
        intent, amount, currency, currencyExplicit, category, wallet, destination, goal, date,
        description, rate, fee, List.copyOf(problems));
  }

  // ------------------------------------------------------------------ pieces

  /** NFKC, Khmer digits to ASCII, single spaces. */
  public static String normalize(String s) {
    s = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC);
    var sb = new StringBuilder(s.length());
    for (char c : s.toCharArray()) sb.append(c >= '០' && c <= '៩' ? (char) ('0' + (c - '០')) : c);
    return sb.toString().replaceAll("\\s+", " ").trim();
  }

  /**
   * Parses "3.50", "20,000", "1,234.5". Rejects "3,50", "1.234.5" and other ambiguous groupings.
   */
  public static BigDecimal number(String raw) {
    if (raw.matches("\\d+(\\.\\d+)?")) return new BigDecimal(raw);
    if (raw.matches("\\d{1,3}(,\\d{3})+(\\.\\d+)?")) return new BigDecimal(raw.replace(",", ""));
    return null;
  }

  static String currencyOf(String symbol) {
    String s = symbol.toLowerCase(Locale.ROOT);
    return s.matches(USD) ? "USD" : "KHR";
  }

  private static String cut(String s, int start, int end) {
    return (s.substring(0, start) + " " + s.substring(end)).replaceAll("\\s+", " ").trim();
  }

  private static boolean containsWord(String text, String word) {
    return Pattern.compile("(?<![\\p{L}])" + Pattern.quote(word) + "(?![\\p{L}])", Pattern.CASE_INSENSITIVE)
        .matcher(text)
        .find();
  }

  private static String stripWords(String text, String... words) {
    for (String w : words)
      text =
          text.replaceAll("(?i)(?<![\\p{L}])" + Pattern.quote(w) + "(?![\\p{L}])", " ");
    return text.replaceAll("\\s+", " ").trim();
  }

  private static List<Wallet> walletsIn(String text, Context ctx) {
    String lower = text.toLowerCase(Locale.ROOT);
    Set<Wallet> found = new LinkedHashSet<>();
    for (var w : ctx.wallets())
      if (containsWord(lower, w.name().toLowerCase(Locale.ROOT))
          || containsWord(lower, w.name().split(" ")[0].toLowerCase(Locale.ROOT))
              && w.name().split(" ")[0].length() >= 3
              && !List.of("cash").contains(w.name().split(" ")[0].toLowerCase(Locale.ROOT)))
        found.add(w);
    // "cash" alone matches only when exactly one cash wallet exists.
    var cash = ctx.wallets().stream().filter(w -> w.name().toLowerCase(Locale.ROOT).startsWith("cash")).toList();
    if (containsWord(lower, "cash") && cash.size() == 1 && found.isEmpty()) found.add(cash.getFirst());
    ctx.walletAliases()
        .forEach(
            (alias, id) -> {
              if (containsWord(lower, alias.toLowerCase(Locale.ROOT)))
                ctx.wallets().stream().filter(w -> w.id().equals(id)).forEach(found::add);
            });
    return new ArrayList<>(found);
  }

  private static Wallet uniqueWallet(String text, Context ctx, List<String> problems, String what) {
    var found = walletsIn(text, ctx);
    if (found.size() == 1) return found.getFirst();
    problems.add(found.isEmpty() ? what : "ambiguous_" + what);
    return null;
  }

  private static Category category(String lower, String type, Context ctx) {
    var ofType = ctx.categories().stream().filter(c -> c.type().equals(type)).toList();
    for (var e : ctx.categoryAliases().entrySet())
      if (containsWord(lower, e.getKey().toLowerCase(Locale.ROOT)))
        for (var c : ofType) if (c.id().equals(e.getValue())) return c;
    for (var c : ofType)
      if (containsWord(lower, c.name().toLowerCase(Locale.ROOT))) return c;
    for (var e : CATEGORY_WORDS.entrySet())
      if (lower.contains(e.getKey()))
        for (var c : ofType) if (c.name().equalsIgnoreCase(e.getValue())) return c;
    return null;
  }

  private static String describe(String text, Context ctx, Intent intent) {
    String d = text;
    d = stripWords(d, "spent", "spend", "paid", "on", "using", "with", "for", "from", "i", "via", "expense", "income", "received", "bought", "to", "transfer", "save", "withdraw", "goal");
    for (var w : ctx.wallets()) d = stripWords(d, w.name(), w.name().split(" ")[0]);
    for (var a : ctx.walletAliases().keySet()) d = stripWords(d, a);
    d = d.replaceAll("^[+\\-:,.\\s]+|[+\\-:,.\\s]+$", "").trim();
    if (intent == Intent.TRANSFER || intent == Intent.SAVING_CONTRIBUTION || intent == Intent.SAVING_WITHDRAWAL) return "";
    if (d.length() > 160) d = d.substring(0, 160);
    return d.isEmpty() ? d : Character.toUpperCase(d.charAt(0)) + d.substring(1);
  }
}
