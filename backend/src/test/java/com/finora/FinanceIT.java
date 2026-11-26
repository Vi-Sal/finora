package com.finora;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.finora.common.Db;
import com.finora.dashboard.Reports;
import com.finora.recurring.*;
import com.finora.saving.Savings;
import com.finora.security.Identity;
import com.finora.transaction.Ledger;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.*;
import org.springframework.security.oauth2.core.oidc.user.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

@Testcontainers
@SpringBootTest(
    properties = {
      "GOOGLE_CLIENT_ID=test-client",
      "GOOGLE_CLIENT_SECRET=test-only",
      "GOOGLE_ALLOWED_EMAILS=test@example.invalid",
      "finora.scheduler-delay=600000"
    })
@AutoConfigureMockMvc
class FinanceIT {
  @Container
  static final PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("DATABASE_URL", pg::getJdbcUrl);
    r.add("DATABASE_USERNAME", pg::getUsername);
    r.add("DATABASE_PASSWORD", pg::getPassword);
  }

  @Autowired Db db;
  @Autowired Identity identity;
  @Autowired Ledger ledger;
  @Autowired Reports reports;
  @Autowired Recurrence recurrence;
  @Autowired MockMvc http;
  UUID u, w, category, income;
  OidcUser principal;
  LocalDate today;

  private OidcUser principal(String email, boolean verified) {
    var now = Instant.now();
    return new DefaultOidcUser(
        List.of(),
        new OidcIdToken(
            "test",
            now,
            now.plusSeconds(60),
            Map.of(
                "sub",
                UUID.randomUUID().toString(),
                "email",
                email,
                "email_verified",
                verified,
                "name",
                "Test User")));
  }

  @BeforeEach
  void setup() {
    principal = principal("test@example.invalid", true);
    identity.provision(principal);
    u =
        db.jdbc
            .sql("select id from users where google_sub=?")
            .param(principal.getSubject())
            .query(UUID.class)
            .single();
    today = db.today(u);
    w = wallet("USD");
    category = cat("EXPENSE");
    income = cat("INCOME");
  }

  UUID wallet(String currency) {
    return db.insert(
        "insert into wallets(user_id,name,type,currency) values(:u,'Cash','CASH',:c) returning id",
        "u",
        u,
        "c",
        currency);
  }

  UUID cat(String t) {
    return (UUID)
        db.rows("select id from categories where user_id=:u and type=:t", "u", u, "t", t)
            .getFirst()
            .get("id");
  }

  Ledger.Entry entry(String type, String n, UUID to, String rate, String fee) {
    return new Ledger.Entry(
        type,
        "Daily entry",
        new BigDecimal(n),
        w,
        to,
        type.equals("EXPENSE") ? category : type.equals("INCOME") ? income : null,
        today,
        null,
        rate == null ? null : new BigDecimal(rate),
        fee == null ? null : new BigDecimal(fee),
        List.of("work"),
        null);
  }

  void fund(String n) {
    ledger.adjust(u, w, new BigDecimal(n), "Opening", "OPENING");
  }

  void amount(String expected, Object actual) {
    assertEquals(0, new BigDecimal(expected).compareTo((BigDecimal) actual));
  }

  BigDecimal balance(UUID id) {
    return (BigDecimal)
        db.row("select balance from wallet_balances where id=:id", "id", id).get("balance");
  }

  Map<String, Object> summary() {
    return reports.summary(reports.period(u, Map.of()));
  }

  @Test
  void migrationAndAllowlist() {
    assertEquals(
        19,
        db.jdbc
            .sql(
                "select count(*) from information_schema.tables where table_schema='finora' and"
                    + " table_type='BASE TABLE' and table_name<>'flyway_schema_history'")
            .query(Integer.class)
            .single());
    identity.provision(principal);
    assertEquals(26, db.rows("select id from categories where user_id=:u", "u", u).size());
    assertThrows(
        OAuth2AuthenticationException.class,
        () -> identity.provision(principal("other@example.invalid", true)));
    assertThrows(
        OAuth2AuthenticationException.class,
        () -> identity.provision(principal("test@example.invalid", false)));
  }

  @Test
  void postEditReverseAndRefund() {
    fund("100");
    var key = UUID.randomUUID();
    var e = entry("EXPENSE", "25", null, null, null);
    UUID id = ledger.post(u, e, key);
    assertEquals(id, ledger.post(u, e, key));
    amount("75", balance(w));
    assertThrows(
        ResponseStatusException.class,
        () -> ledger.post(u, entry("EXPENSE", "26", null, null, null), key));
    var edited = ledger.replace(u, id, entry("EXPENSE", "30", null, null, null), UUID.randomUUID());
    amount("70", balance(w));
    var refund =
        ledger.post(
            u,
            new Ledger.Entry(
                "REFUND",
                "Partial refund",
                BigDecimal.TEN,
                w,
                null,
                null,
                today,
                null,
                null,
                null,
                null,
                edited),
            UUID.randomUUID());
    amount("80", balance(w));
    amount("20", summary().get("expenses"));
    ledger.reverse(u, refund, true);
    ledger.reverse(u, edited, true);
    amount("100", balance(w));
    amount("0", summary().get("income"));
    assertNull(summary().get("savings_rate"));
  }

  @Test
  void transfersAndMissingRates() {
    fund("100");
    UUID second = wallet("USD"), riel = wallet("KHR");
    ledger.post(u, entry("TRANSFER", "10", second, null, null), UUID.randomUUID());
    amount("10", balance(second));
    ledger.post(u, entry("TRANSFER", "20", riel, "4050.12345678", "1.25"), UUID.randomUUID());
    amount("81002.4691", balance(riel));
    amount("68.75", balance(w));
    assertNull(summary().get("balance"));
    amount("1.25", summary().get("expenses"));
    assertThrows(
        ResponseStatusException.class,
        () -> ledger.post(u, entry("TRANSFER", "80", second, null, null), UUID.randomUUID()));
    amount("10", balance(second));
  }

  @Test
  void concurrentDebits() {
    fund("50");
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var tasks =
          java.util.stream.IntStream.range(0, 2)
              .mapToObj(
                  i ->
                      pool.submit(
                          () -> {
                            try {
                              ledger.post(
                                  u, entry("EXPENSE", "40", null, null, null), UUID.randomUUID());
                              return 1;
                            } catch (ResponseStatusException ex) {
                              return 0;
                            }
                          }))
              .toList();
      int count =
          tasks.stream()
              .mapToInt(
                  t -> {
                    try {
                      return t.get();
                    } catch (Exception ex) {
                      throw new RuntimeException(ex);
                    }
                  })
              .sum();
      assertEquals(1, count);
      amount("10", balance(w));
    }
  }

  @Test
  void csrfIsolationAndSavingLimits() throws Exception {
    http.perform(get("/api/v1/wallets")).andExpect(status().isUnauthorized());
    http.perform(post("/api/v1/wallets").with(oidcLogin().oidcUser(principal)))
        .andExpect(status().isForbidden());
    var other = principal("test@example.invalid", true);
    identity.provision(other);
    http.perform(get("/api/v1/wallets/" + w).with(oidcLogin().oidcUser(other)))
        .andExpect(status().isNotFound());
    fund("100");
    UUID goal =
        db.insert(
            "insert into saving_goals(user_id,name,currency,target_amount,target_date)"
                + " values(:u,'Trip','USD',200,:d) returning id",
            "u",
            u,
            "d",
            today.plusMonths(4));
    String endpoint = "/api/v1/saving-goals/" + goal;
    String body = "{\"wallet_id\":\"" + w + "\",\"amount\":\"60\"}";
    var key = UUID.randomUUID();
    for (int i = 0; i < 2; i++)
      http.perform(
              post(endpoint + "/contributions")
                  .with(csrf())
                  .with(oidcLogin().oidcUser(principal))
                  .header("Idempotency-Key", key)
                  .contentType("application/json")
                  .content(body))
          .andExpect(status().isOk());
    http.perform(
            post(endpoint + "/contributions")
                .with(csrf())
                .with(oidcLogin().oidcUser(principal))
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isUnprocessableEntity());
    assertThrows(
        ResponseStatusException.class,
        () -> ledger.post(u, entry("EXPENSE", "50", null, null, null), UUID.randomUUID()));
    amount("40", summary().get("available"));
    amount("100", balance(w));
    http.perform(
            post(endpoint + "/withdrawals")
                .with(csrf())
                .with(oidcLogin().oidcUser(principal))
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isOk());
    amount("100", summary().get("available"));
  }

  @Test
  void monthlyRecurringAndBudget() throws Exception {
    fund("100");
    UUID rule =
        db.insert(
            "insert into"
                + " recurring_transactions(user_id,name,type,wallet_id,category_id,amount,frequency,start_date,next_date)"
                + " values(:u,'Coffee','EXPENSE',:w,:c,5,'MONTHLY',:d,:d) returning id",
            "u",
            u,
            "w",
            w,
            "c",
            category,
            "d",
            today);
    recurrence.generate(u);
    recurrence.generate(u);
    UUID occ =
        (UUID)
            db.row(
                    "select id from recurring_occurrences where rule_id=:r and scheduled_date=:d",
                    "r",
                    rule,
                    "d",
                    today)
                .get("id");
    recurrence.confirm(u, occ);
    recurrence.confirm(u, occ);
    amount("95", balance(w));
    ledger.post(u, entry("INCOME", "20", null, null, null), UUID.randomUUID());
    amount("75", summary().get("savings_rate"));
    db.run(
        "insert into budgets(user_id,name,currency,amount,start_date,end_date)"
            + " values(:u,'Monthly','USD',80,:s,:e)",
        "u",
        u,
        "s",
        today.withDayOfMonth(1),
        "e",
        YearMonth.from(today).atEndOfMonth());
    amount("75", summary().get("budget_remaining"));
    http.perform(get("/api/v1/budgets").with(oidcLogin().oidcUser(principal)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].spent").isString());
    for (String route :
        List.of(
            "/dashboard/cash-flow",
            "/dashboard/balance-trend",
            "/dashboard/spending-breakdown",
            "/dashboard/insights",
            "/calendar",
            "/transactions",
            "/transactions/export",
            "/analytics/overview",
            "/analytics/patterns",
            "/users/me/export"))
      http.perform(get("/api/v1" + route).with(oidcLogin().oidcUser(principal)))
          .andExpect(status().isOk());
  }

  @Test
  void calendarBoundaries() {
    assertEquals(
        LocalDate.of(2025, 3, 31),
        Recurrence.next(LocalDate.of(2025, 2, 28), LocalDate.of(2025, 1, 31), "MONTHLY", 1));
    assertEquals(
        LocalDate.of(2024, 2, 29),
        Recurrence.next(LocalDate.of(2024, 1, 31), LocalDate.of(2024, 1, 31), "MONTHLY", 1));
    db.run("update user_preferences set timezone='Pacific/Kiritimati' where user_id=:u", "u", u);
    assertEquals(LocalDate.now(ZoneId.of("Pacific/Kiritimati")), db.today(u));
  }

  @Test
  void projections() {
    var s =
        new Savings.Scenario(
            new BigDecimal("240"),
            BigDecimal.ZERO,
            new BigDecimal("20"),
            today.plusYears(1),
            BigDecimal.ZERO,
            "MONTHLY");
    amount("240", Savings.project(s, today).get("projected"));
    assertEquals(today.plusYears(1), Savings.project(s, today).get("completion"));
  }

  @Autowired com.finora.notification.PlanningNotices planningNotices;

  @Test
  void historyKeepsItsRateAndBudgetAlertsDeduplicate() {
    db.run(
        "insert into exchange_rates(user_id,effective_date,khr_per_usd) values(:u,:d,4000)",
        "u",
        u,
        "d",
        today);
    UUID riel = wallet("KHR");
    ledger.adjust(u, riel, new BigDecimal("80000"), "Cash", "OPENING");
    ledger.post(
        u,
        new Ledger.Entry(
            "EXPENSE",
            "Dinner",
            new BigDecimal("20000"),
            riel,
            null,
            category,
            today,
            null,
            null,
            null,
            null,
            null),
        UUID.randomUUID());
    db.run("update exchange_rates set khr_per_usd=5000 where user_id=:u", "u", u);
    amount("5", summary().get("expenses"));
    amount("12", summary().get("balance"));
    db.run(
        "insert into budgets(user_id,name,currency,amount,start_date,end_date)"
            + " values(:u,'Food','USD',6,:d,:d)",
        "u",
        u,
        "d",
        today);
    planningNotices.refresh(u);
    planningNotices.refresh(u);
    assertEquals(
        1,
        db.rows("select id from notifications where user_id=:u and kind='BUDGET_WARNING'", "u", u)
            .size());
  }

  @Test
  void simulatorAndFormErrorsAreSafe() throws Exception {
    http.perform(
            post("/api/v1/saving-goals/simulate")
                .with(oidcLogin().oidcUser(principal))
                .with(csrf())
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.fields.target").exists());
    http.perform(get("/api/v1/receipts/config").with(oidcLogin().oidcUser(principal)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(false));
    http.perform(get("/v3/api-docs").with(oidcLogin().oidcUser(principal)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/v1/transactions']").exists());
  }

  @Test
  void accountRemovalIsConfirmedAndScoped() throws Exception {
    fund("20");
    UUID spending = ledger.post(u, entry("EXPENSE", "3", null, null, null), UUID.randomUUID());
    db.run(
        "insert into"
            + " transaction_attachments(user_id,transaction_id,storage_key,media_type,byte_size)"
            + " values(:u,:id,:k,'application/pdf',123)",
        "u",
        u,
        "id",
        spending,
        "k",
        u + "/test");
    http.perform(
            delete("/api/v1/users/me")
                .with(oidcLogin().oidcUser(principal))
                .with(csrf())
                .contentType("application/json")
                .content("{\"confirmation\":\"no\"}"))
        .andExpect(status().isUnprocessableEntity());
    http.perform(
            delete("/api/v1/users/me")
                .with(oidcLogin().oidcUser(principal))
                .with(csrf())
                .contentType("application/json")
                .content("{\"confirmation\":\"DELETE FINORA\"}"))
        .andExpect(status().isNoContent());
    assertTrue(db.rows("select id from users where id=:u", "u", u).isEmpty());
    assertEquals(
        1,
        db.rows("select id from receipt_deletions where storage_key=:k", "k", u + "/test").size());
  }

  @Test
  void transferAndReserveCommitTogether() throws Exception {
    fund("100");
    UUID target = wallet("USD");
    UUID goal =
        db.insert(
            "insert into saving_goals(user_id,name,currency,target_amount,target_date)"
                + " values(:u,'Emergency','USD',500,:d) returning id",
            "u",
            u,
            "d",
            today.plusYears(1));
    var body =
        String.format(
            "{\"source_wallet_id\":\"%s\",\"destination_wallet_id\":\"%s\",\"amount\":\"30\",\"transaction_date\":\"%s\"}",
            w, target, today);
    UUID key = UUID.randomUUID();
    for (int i = 0; i < 2; i++)
      http.perform(
              post("/api/v1/saving-goals/" + goal + "/fund-with-transfer")
                  .with(oidcLogin().oidcUser(principal))
                  .with(csrf())
                  .header("Idempotency-Key", key)
                  .contentType("application/json")
                  .content(body))
          .andExpect(status().isOk());
    amount("70", balance(w));
    amount("30", balance(target));
    amount("70", summary().get("available"));
    amount("100", summary().get("balance"));
    db.run("update saving_goals set status='PAUSED' where id=:id", "id", goal);
    http.perform(
            post("/api/v1/saving-goals/" + goal + "/fund-with-transfer")
                .with(oidcLogin().oidcUser(principal))
                .with(csrf())
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isUnprocessableEntity());
    amount("70", balance(w));
    amount("30", balance(target));
  }
}
