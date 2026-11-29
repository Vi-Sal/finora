package com.finora.telegram;

import static com.finora.telegram.TransactionTextParser.Intent.*;
import static org.junit.jupiter.api.Assertions.*;

import com.finora.telegram.TransactionTextParser.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;

class TransactionTextParserTest {
  static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
  static final Wallet ABA = new Wallet(UUID.randomUUID(), "ABA Bank", "USD");
  static final Wallet ACLEDA = new Wallet(UUID.randomUUID(), "ACLEDA Bank", "USD");
  static final Wallet RIEL = new Wallet(UUID.randomUUID(), "Cash KHR", "KHR");
  static final Category FOOD = new Category(UUID.randomUUID(), "Food & dining", "EXPENSE");
  static final Category FUEL = new Category(UUID.randomUUID(), "Fuel", "EXPENSE");
  static final Category INTERNET = new Category(UUID.randomUUID(), "Internet", "EXPENSE");
  static final Category SALARY = new Category(UUID.randomUUID(), "Salary", "INCOME");
  static final Category FREELANCE = new Category(UUID.randomUUID(), "Freelance", "INCOME");
  static final Goal WEDDING = new Goal(UUID.randomUUID(), "Wedding Fund", "USD");
  static final Context CTX =
      new Context(
          List.of(ABA, ACLEDA, RIEL),
          List.of(FOOD, FUEL, INTERNET, SALARY, FREELANCE),
          List.of(WEDDING),
          Map.of(),
          Map.of("wing", RIEL.id()),
          TODAY,
          "USD");

  static Draft p(String s) {
    return TransactionTextParser.parse(s, CTX);
  }

  static void money(String expected, BigDecimal actual) {
    assertEquals(0, new BigDecimal(expected).compareTo(actual), "amount " + actual);
  }

  @Test
  void englishExpenses() {
    var d = p("Lunch $3.50");
    assertEquals(EXPENSE, d.intent());
    money("3.50", d.amount());
    assertEquals("USD", d.currency());
    assertEquals(FOOD, d.category());
    assertEquals("Lunch", d.description());
    assertEquals(TODAY, d.date());
    assertTrue(d.problems().isEmpty(), d.problems().toString());

    d = p("Coffee 6000 KHR");
    money("6000", d.amount());
    assertEquals("KHR", d.currency());
    assertEquals(FOOD, d.category());

    d = p("Coffee 6,000៛");
    money("6000", d.amount());
    assertEquals("KHR", d.currency());

    d = p("Fuel 10$ ABA");
    money("10", d.amount());
    assertEquals(ABA, d.wallet());
    assertEquals(FUEL, d.category());
    assertEquals("Fuel", d.description());

    d = p("Internet bill $15");
    assertEquals(INTERNET, d.category());
    d = p("Food $4 yesterday");
    assertEquals(TODAY.minusDays(1), d.date());
    assertEquals(FOOD, d.category());
  }

  @Test
  void englishIncome() {
    var d = p("+650 Salary");
    assertEquals(INCOME, d.intent());
    money("650", d.amount());
    assertEquals(SALARY, d.category());
    d = p("Salary $500");
    assertEquals(INCOME, d.intent());
    d = p("Received $200 freelance");
    assertEquals(INCOME, d.intent());
    assertEquals(FREELANCE, d.category());
    d = p("Bonus 100 USD");
    assertEquals(INCOME, d.intent());
    money("100", d.amount());
  }

  @Test
  void khmer() {
    var d = p("បាយ 12000 រៀល");
    assertEquals(EXPENSE, d.intent());
    money("12000", d.amount());
    assertEquals("KHR", d.currency());
    assertEquals(FOOD, d.category());
    d = p("កាហ្វេ 2$");
    money("2", d.amount());
    assertEquals("USD", d.currency());
    assertEquals(FOOD, d.category());
    d = p("សាំង 20000៛");
    assertEquals(FUEL, d.category());
    d = p("ប្រាក់ខែ 500$");
    assertEquals(INCOME, d.intent());
    assertEquals(SALARY, d.category());
    d = p("ចំណូល 100 ដុល្លារ");
    assertEquals(INCOME, d.intent());
    assertEquals("USD", d.currency());
    // Khmer digits.
    d = p("បាយ ១២០០០ រៀល");
    money("12000", d.amount());
    d = p("ចំណាយ 15000 រៀល ម្សិលមិញ");
    assertEquals(EXPENSE, d.intent());
    assertEquals(TODAY.minusDays(1), d.date());
  }

  @Test
  void transfersAndSavings() {
    var d = p("Transfer $100 ABA to ACLEDA");
    assertEquals(TRANSFER, d.intent());
    assertEquals(ABA, d.wallet());
    assertEquals(ACLEDA, d.destination());
    money("100", d.amount());
    assertTrue(d.problems().isEmpty(), d.problems().toString());
    d = p("Transfer $10 ABA to Wing");
    assertTrue(d.problems().contains("rate_required"));
    d = p("Transfer $10 ABA to Wing rate 4100 fee 0.5");
    money("4100", d.rate());
    money("0.5", d.fee());
    assertFalse(d.problems().contains("rate_required"));
    assertFalse(d.problems().contains("multiple_amounts"));
    d = p("Transfer $10 ABA to ABA Bank");
    assertTrue(d.problems().contains("same_wallet"));

    d = p("Save $250 for wedding fund");
    assertEquals(SAVING_CONTRIBUTION, d.intent());
    assertEquals(WEDDING, d.goal());
    money("250", d.amount());
  }

  @Test
  void problemsAreReportedNotGuessed() {
    assertTrue(p("Lunch 3,50").problems().contains("amount_format"));
    assertTrue(p("Lunch 1.234.5").problems().contains("amount_format"));
    assertTrue(p("Lunch -5$").problems().contains("negative"));
    assertTrue(p("Lunch $0").problems().contains("amount_zero"));
    assertTrue(p("Lunch $3 and $4").problems().contains("multiple_amounts"));
    assertTrue(p("Lunch 6000 KHR ABA").problems().contains("currency_mismatch"));
    assertTrue(p("Paid salary $5").problems().contains("conflicting_intent"));
    assertTrue(p("Taxi $5 tomorrow").problems().contains("future"));
    assertTrue(p("hello there").problems().contains("missing_amount"));
    assertEquals(UNKNOWN, p("hello there").intent());
    assertEquals(BALANCE_QUERY, p("balance").intent());
    assertEquals(REPORT_QUERY, p("monthly report").intent());
    // An unknown category is left for the user to choose.
    assertNull(p("Gadget $40").category());
    // Explicit dates; impossible dates are reported.
    assertEquals(LocalDate.of(2026, 11, 25), p("Lunch $3 2026-11-25").date());
    assertEquals(LocalDate.of(2026, 11, 20), p("Lunch $3 20/11").date());
    assertTrue(p("Lunch $3 2026-02-31").problems().contains("date"));
  }

  @Test
  void timezoneBoundaryUsesTheSuppliedLocalDay() {
    var lateNight =
        new Context(CTX.wallets(), CTX.categories(), CTX.goals(), Map.of(), Map.of(), LocalDate.of(2026, 1, 1), "USD");
    assertEquals(LocalDate.of(2025, 12, 31), TransactionTextParser.parse("Taxi $2 yesterday", lateNight).date());
  }
}
