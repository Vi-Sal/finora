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
import com.finora.security.Tokens;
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
      "finora.scheduler-delay=600000",
      "MAIL_USERNAME=mailer@example.invalid",
      "finora.auth-requests-per-minute=1000",
      "finora.jwt.secret=test-only-secret-key-with-at-least-32-bytes"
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
  @Autowired CapturingMail mail;

  @org.springframework.boot.test.context.TestConfiguration
  static class Mail {
    @org.springframework.context.annotation.Bean
    CapturingMail capturingMail() {
      return new CapturingMail();
    }
  }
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
  void pingIsPublicAndUncached() throws Exception {
    http.perform(get("/api/v1/ping"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ok"))
        .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
  }

  @Test
  void migrationAndAllowlist() {
    assertEquals(
        31,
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

  int rows(String table) {
    return db.rows("select id from " + table + " where user_id=:u", "u", u).size();
  }

  @Test
  void editOverwritesInPlaceAndDeleteRemovesPermanently() {
    fund("100");
    var key = UUID.randomUUID();
    var e = entry("EXPENSE", "25", null, null, null);
    UUID id = ledger.post(u, e, key);
    assertEquals(id, ledger.post(u, e, key));
    amount("75", balance(w));
    assertThrows(
        ResponseStatusException.class,
        () -> ledger.post(u, entry("EXPENSE", "26", null, null, null), key));
    // Editing keeps the same record: no reversed copy, balance recalculated.
    var edited = ledger.update(u, id, entry("EXPENSE", "30", null, null, null), UUID.randomUUID());
    assertEquals(id, edited);
    amount("70", balance(w));
    assertEquals(2, rows("transactions"));
    assertTrue(
        db.rows("select id from transactions where user_id=:u and status='REVERSED'", "u", u)
            .isEmpty());
    amount("30", db.row("select amount from transactions where id=:id", "id", id).get("amount"));
    var refund =
        ledger.post(
            u,
            new Ledger.Entry(
                "REFUND", "Partial refund", BigDecimal.TEN, w, null, null, today, null, null,
                null, null, edited),
            UUID.randomUUID());
    amount("80", balance(w));
    amount("20", summary().get("expenses"));
    // An edit cannot drop below what was already refunded; nothing changes.
    assertThrows(
        ResponseStatusException.class,
        () -> ledger.update(u, id, entry("EXPENSE", "5", null, null, null), UUID.randomUUID()));
    amount("80", balance(w));
    assertThrows(ResponseStatusException.class, () -> ledger.delete(u, id));
    ledger.delete(u, refund);
    ledger.delete(u, id);
    amount("100", balance(w));
    amount("0", summary().get("expenses"));
    assertEquals(1, rows("transactions"));
    // The removed versions stay in the audit log.
    assertEquals(
        2,
        db.rows(
                "select id from audit_logs where user_id=:u and details is not null and action in"
                    + " ('TRANSACTION_EDITED','TRANSACTION_DELETED') and resource_id=:id",
                "u",
                u,
                "id",
                id)
            .size());
    assertNull(summary().get("savings_rate"));
  }

  @Test
  void deletingATransferRemovesItsFeeAndBalancesStayValid() {
    fund("100");
    UUID second = wallet("USD");
    UUID transfer =
        ledger.post(u, entry("TRANSFER", "40", second, null, "2"), UUID.randomUUID());
    amount("58", balance(w));
    amount("2", summary().get("expenses"));
    // Editing the transfer replaces its fee too.
    ledger.update(u, transfer, entry("TRANSFER", "30", second, null, "1"), UUID.randomUUID());
    amount("69", balance(w));
    amount("30", balance(second));
    assertEquals(
        1,
        db.rows("select id from transactions where user_id=:u and type='FEE'", "u", u).size());
    ledger.post(u, entry("EXPENSE", "25", null, null, null), UUID.randomUUID()).toString();
    // Second wallet spent: deleting the transfer would leave it negative, so it is refused.
    UUID spend =
        ledger.post(
            u,
            new Ledger.Entry(
                "EXPENSE", "Taxi", new BigDecimal("20"), second, null, category, today, null,
                null, null, null, null),
            UUID.randomUUID());
    assertThrows(ResponseStatusException.class, () -> ledger.delete(u, transfer));
    amount("10", balance(second));
    ledger.delete(u, spend);
    ledger.delete(u, transfer);
    amount("75", balance(w));
    amount("0", balance(second));
    assertTrue(
        db.rows("select id from transactions where user_id=:u and type='FEE'", "u", u).isEmpty());
  }

  @Test
  void deletingAConfirmedRecurringPaymentMakesItPayableAgain() {
    fund("100");
    db.run(
        "insert into"
            + " recurring_transactions(user_id,name,type,wallet_id,category_id,amount,frequency,start_date,next_date)"
            + " values(:u,'Internet','EXPENSE',:w,:c,10,'MONTHLY',:d,:d)",
        "u",
        u,
        "w",
        w,
        "c",
        category,
        "d",
        today);
    recurrence.generate(u);
    UUID occurrence =
        (UUID)
            db.row(
                    "select id from recurring_occurrences where user_id=:u and scheduled_date=:d",
                    "u",
                    u,
                    "d",
                    today)
                .get("id");
    UUID tx = (UUID) recurrence.confirm(u, occurrence).get("id");
    amount("90", balance(w));
    ledger.delete(u, tx);
    amount("100", balance(w));
    assertEquals(
        "PENDING",
        db.row("select status from recurring_occurrences where id=:id", "id", occurrence)
            .get("status"));
    UUID again = (UUID) recurrence.confirm(u, occurrence).get("id");
    assertNotEquals(tx, again);
    amount("90", balance(w));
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

  Ledger.Entry titled(String type, String title, String n, UUID cat) {
    return new Ledger.Entry(
        type, title, new BigDecimal(n), w, null, cat, today, null, null, null, null, null);
  }

  @Test
  void reconciliationPostsOnlyTheDifference() throws Exception {
    fund("100");
    for (int i = 0; i < 2; i++)
      http.perform(
              post("/api/v1/wallets/" + w + "/reconcile")
                  .with(csrf())
                  .with(oidcLogin().oidcUser(principal))
                  .contentType("application/json")
                  .content("{\"actual_balance\":\"87.5\"}"))
          .andExpect(status().isOk());
    amount("87.5", balance(w));
    assertEquals(
        1,
        db.rows(
                "select id from transactions where user_id=:u and type='ADJUSTMENT'", "u", u)
            .size());
    // Reconciliation is neither income nor expense.
    amount("0", summary().get("expenses"));
    amount("0", summary().get("income"));
    http.perform(
            post("/api/v1/wallets/" + w + "/reconcile")
                .with(csrf())
                .with(oidcLogin().oidcUser(principal))
                .contentType("application/json")
                .content("{\"actual_balance\":\"-1\"}"))
        .andExpect(status().isUnprocessableEntity());
  }

  @Test
  void searchTreatsWildcardsLiterally() throws Exception {
    fund("100");
    ledger.post(u, titled("EXPENSE", "100% juice", "3", category), UUID.randomUUID());
    ledger.post(u, titled("EXPENSE", "Lunch", "4", category), UUID.randomUUID());
    http.perform(get("/api/v1/transactions").param("search", "%").with(oidcLogin().oidcUser(principal)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1));
    http.perform(get("/api/v1/transactions").param("search", "_").with(oidcLogin().oidcUser(principal)))
        .andExpect(jsonPath("$.total").value(0));
    // Expenses report a negative direction for display.
    http.perform(
            get("/api/v1/transactions?search=lunch").with(oidcLogin().oidcUser(principal)))
        .andExpect(jsonPath("$.items[0].direction").value(-1));
  }

  @Test
  void insightsFollowRecordedActivity() {
    fund("1000");
    ledger.post(u, titled("INCOME", "Salary", "500", income), UUID.randomUUID());
    ledger.post(u, titled("EXPENSE", "Groceries", "90", category), UUID.randomUUID());
    var period = reports.period(u, Map.of());
    db.run(
        "insert into budgets(user_id,name,currency,amount,start_date,end_date)"
            + " values(:u,'Monthly',:c,100,:f,:t)",
        "u",
        u,
        "c",
        "USD",
        "f",
        period.from(),
        "t",
        period.to());
    db.run(
        "insert into saving_goals(user_id,name,currency,target_amount,target_date,planned_amount)"
            + " values(:u,'Laptop','USD',1000,:d,10)",
        "u",
        u,
        "d",
        today.plusMonths(2));
    var titles =
        reports.insights(period).stream().map(i -> i.get("title").toString()).toList();
    assertTrue(titles.contains("Largest expense category"), titles.toString());
    assertTrue(titles.contains("Budget approaching its limit"), titles.toString());
    assertTrue(titles.contains("Saving goal behind schedule"), titles.toString());
    assertTrue(
        reports.insights(period).stream()
            .anyMatch(i -> i.get("body").toString().contains("100%")));
  }

  @Test
  void raisingACompletedTargetReopensTheGoal() throws Exception {
    fund("100");
    UUID goal =
        db.insert(
            "insert into saving_goals(user_id,name,currency,target_amount,target_date)"
                + " values(:u,'Bike','USD',50,:d) returning id",
            "u",
            u,
            "d",
            today.plusMonths(3));
    http.perform(
            post("/api/v1/saving-goals/" + goal + "/contributions")
                .with(csrf())
                .with(oidcLogin().oidcUser(principal))
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType("application/json")
                .content("{\"wallet_id\":\"" + w + "\",\"amount\":\"50\"}"))
        .andExpect(jsonPath("$.status").value("COMPLETED"));
    http.perform(
            put("/api/v1/saving-goals/" + goal)
                .with(csrf())
                .with(oidcLogin().oidcUser(principal))
                .contentType("application/json")
                .content(
                    "{\"name\":\"Bike\",\"currency\":\"USD\",\"target_amount\":\"80\","
                        + "\"target_date\":\""
                        + today.plusMonths(3)
                        + "\",\"status\":\"COMPLETED\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));
    // Saving allocations reserve funds without reducing the balance.
    amount("100", balance(w));
    amount("50", summary().get("available"));
  }

  @Test
  void invalidEnumsAreRejectedWithValidationErrors() throws Exception {
    http.perform(
            post("/api/v1/wallets")
                .with(csrf())
                .with(oidcLogin().oidcUser(principal))
                .contentType("application/json")
                .content("{\"name\":\"X\",\"type\":\"CRYPTO\",\"currency\":\"USD\"}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.fields.type").exists());
  }

  jakarta.servlet.http.Cookie[] login(String identifier, String password, int status)
      throws Exception {
    var r =
        http.perform(
                post("/api/v1/auth/login")
                    .with(csrf())
                    .contentType("application/json")
                    .content(
                        "{\"identifier\":\"" + identifier + "\",\"password\":\"" + password + "\"}"))
            .andExpect(status().is(status))
            .andReturn();
    return r.getResponse().getCookies();
  }

  String register(String username, String email) throws Exception {
    http.perform(
            post("/api/v1/auth/register")
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"full_name\":\"Dara Sok\",\"username\":\""
                        + username
                        + "\",\"email\":\""
                        + email
                        + "\"}"))
        .andExpect(status().isCreated());
    var otp = mail.lastOneTimePassword();
    assertNotNull(otp);
    return otp;
  }

  @Test
  void passwordSignUpForcesAPasswordChangeBeforeFinancialAccess() throws Exception {
    String name = "dara" + UUID.randomUUID().toString().substring(0, 6);
    String otp = register(name, name + "@example.invalid");
    assertTrue(mail.sent.getLast().getText().contains(name));
    // The same username or email cannot register twice (case-insensitive).
    http.perform(
            post("/api/v1/auth/register")
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"full_name\":\"X\",\"username\":\"other1\",\"email\":\""
                        + name.toUpperCase()
                        + "@example.invalid\"}"))
        .andExpect(status().isConflict());
    // The one-time password is stored hashed, never in plain text.
    var row =
        db.row("select * from users where username=:n", "n", name);
    assertNotEquals(otp, row.get("otp_hash"));
    assertNull(row.get("password_hash"));
    assertEquals(
        26, db.rows("select id from categories where user_id=:u", "u", row.get("id")).size());

    login(name, "wrong-password1", 401);
    var session = login(name + "@EXAMPLE.invalid", otp, 200);
    http.perform(get("/api/v1/auth/me").cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.must_change_password").value(true))
        .andExpect(jsonPath("$.auth_method").value("password"));
    // Financial endpoints stay closed until the password is changed.
    http.perform(get("/api/v1/wallets").cookie(session)).andExpect(status().isForbidden());
    // The forced change right after the one-time-password sign-in does not ask for it again.
    String change = "{\"new_password\":\"%s\"}";
    http.perform(
            post("/api/v1/auth/change-password")
                .cookie(session)
                .with(csrf())
                .contentType("application/json")
                .content(change.formatted("short1")))
        .andExpect(status().isUnprocessableEntity());
    var changed =
        http.perform(
                post("/api/v1/auth/change-password")
                    .cookie(session)
                    .with(csrf())
                    .contentType("application/json")
                    .content(change.formatted("Glacier-2026-safe")))
            .andExpect(status().isNoContent())
            .andReturn();
    assertNotNull(changed);
    // The same tokens now reach financial data: the gate re-reads the account on each request.
    http.perform(get("/api/v1/wallets").cookie(session)).andExpect(status().isOk());
    // The one-time password is single-purpose and is cleared after the change.
    login(name, otp, 401);
    var again = login(name, "Glacier-2026-safe", 200);
    http.perform(get("/api/v1/auth/me").cookie(again))
        .andExpect(jsonPath("$.must_change_password").value(false));
    // A voluntary change still requires the current password.
    for (String body :
        List.of(
            "{\"new_password\":\"Another-pass-42\"}",
            "{\"current_password\":\"wrong-password-1\",\"new_password\":\"Another-pass-42\"}"))
      http.perform(
              post("/api/v1/auth/change-password")
                  .cookie(again)
                  .with(csrf())
                  .contentType("application/json")
                  .content(body))
          .andExpect(status().isUnprocessableEntity());
    // Signed-out requests are rejected.
    http.perform(get("/api/v1/wallets")).andExpect(status().isUnauthorized());
  }

  @Test
  void repeatedFailuresLockAndResetKeepsTheOldPassword() throws Exception {
    String name = "sok" + UUID.randomUUID().toString().substring(0, 6);
    String otp = register(name, name + "@example.invalid");
    var s = login(name, otp, 200);
    http.perform(
            post("/api/v1/auth/change-password")
                .cookie(s)
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"current_password\":\"" + otp + "\",\"new_password\":\"Mekong-River-77\"}"))
        .andExpect(status().isNoContent());
    // Reset emails a new one-time password but the current password still works.
    http.perform(
            post("/api/v1/auth/password-reset")
                .with(csrf())
                .contentType("application/json")
                .content("{\"email\":\"" + name + "@example.invalid\"}"))
        .andExpect(status().isAccepted());
    String resetOtp = mail.lastOneTimePassword();
    assertNotNull(resetOtp);
    login(name, "Mekong-River-77", 200);
    // Unknown emails get the same answer and no email.
    int before = mail.sent.size();
    http.perform(
            post("/api/v1/auth/password-reset")
                .with(csrf())
                .contentType("application/json")
                .content("{\"email\":\"nobody@example.invalid\"}"))
        .andExpect(status().isAccepted());
    assertEquals(before, mail.sent.size());
    for (int i = 0; i < 5; i++) login(name, "Wrong-guess-" + i, 401);
    login(name, "Mekong-River-77", 429);
  }

  static jakarta.servlet.http.Cookie cookie(jakarta.servlet.http.Cookie[] all, String name) {
    return Arrays.stream(all)
        .filter(c -> c.getName().equals(name) && !c.getValue().isEmpty())
        .findFirst()
        .orElse(null);
  }

  org.springframework.test.web.servlet.MvcResult refresh(jakarta.servlet.http.Cookie refresh)
      throws Exception {
    var req = post("/api/v1/auth/refresh").with(csrf());
    if (refresh != null) req.cookie(refresh);
    return http.perform(req).andReturn();
  }

  jakarta.servlet.http.Cookie[] rememberLogin(String name, String password) throws Exception {
    return http.perform(
            post("/api/v1/auth/login")
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"identifier\":\"" + name + "\",\"password\":\"" + password
                        + "\",\"remember\":true}"))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getCookies();
  }

  /** Registers, signs in with the emailed one-time password and sets a real password. */
  String activeAccount(String prefix, String password) throws Exception {
    String name = prefix + UUID.randomUUID().toString().substring(0, 6);
    String otp = register(name, name + "@example.invalid");
    http.perform(
            post("/api/v1/auth/change-password")
                .cookie(login(name, otp, 200))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"current_password\":\"" + otp + "\",\"new_password\":\"" + password
                        + "\"}"))
        .andExpect(status().isNoContent());
    return name;
  }

  @Test
  void jwtCookiesRotateRefreshTokensAndDetectReuse() throws Exception {
    String name = activeAccount("keo", "Angkor-Wat-1113");
    UUID owner = (UUID) db.row("select id from users where username=:n", "n", name).get("id");
    var signedIn = rememberLogin(name, "Angkor-Wat-1113");
    var access = cookie(signedIn, Tokens.ACCESS);
    var refresh1 = cookie(signedIn, Tokens.REFRESH);
    assertNotNull(access);
    assertNotNull(refresh1);
    // Both tokens are JWTs in HttpOnly cookies; the refresh cookie only reaches /api/v1/auth.
    assertEquals(3, access.getValue().split("\\.").length);
    assertTrue(access.isHttpOnly() && refresh1.isHttpOnly());
    assertEquals("/api/v1/auth", refresh1.getPath());
    assertTrue(refresh1.getMaxAge() > 29 * 24 * 3600);
    // Only a hash of the refresh token is stored.
    assertTrue(
        db.rows(
                "select id from auth_sessions where refresh_hash=:t or refresh_hash like :p",
                "t",
                refresh1.getValue(),
                "p",
                "%.%")
            .isEmpty());
    http.perform(get("/api/v1/wallets").cookie(access)).andExpect(status().isOk());

    // Access expired or missing: the refresh cookie alone issues new tokens and rotates.
    var r1 = refresh(refresh1);
    assertEquals(200, r1.getResponse().getStatus());
    var refresh2 = cookie(r1.getResponse().getCookies(), Tokens.REFRESH);
    var access2 = cookie(r1.getResponse().getCookies(), Tokens.ACCESS);
    assertNotEquals(refresh1.getValue(), refresh2.getValue());
    http.perform(get("/api/v1/wallets").cookie(access2)).andExpect(status().isOk());
    // A second tab using the previous refresh token inside the race window is tolerated.
    assertEquals(200, refresh(refresh1).getResponse().getStatus());
    // Later, the old token is a stolen copy: every session is revoked at once.
    db.run(
        "update auth_sessions set rotated_at=now()-interval '5 minutes' where user_id=:u",
        "u",
        owner);
    var stolen = refresh(refresh1);
    assertEquals(401, stolen.getResponse().getStatus());
    assertTrue(stolen.getResponse().getContentAsString().contains("REUSED"));
    assertEquals(401, refresh(refresh2).getResponse().getStatus());
    http.perform(get("/api/v1/wallets").cookie(access2)).andExpect(status().isUnauthorized());

    // Logout revokes immediately: the still-unexpired access JWT stops working.
    var again = rememberLogin(name, "Angkor-Wat-1113");
    http.perform(post("/api/v1/auth/logout").with(csrf()).cookie(again))
        .andExpect(status().isNoContent());
    http.perform(get("/api/v1/wallets").cookie(again)).andExpect(status().isUnauthorized());
    assertEquals(401, refresh(cookie(again, Tokens.REFRESH)).getResponse().getStatus());
    assertEquals(401, refresh(null).getResponse().getStatus());
  }

  @Test
  void signingInOnAnotherDeviceSignsOutTheFirst() throws Exception {
    String name = activeAccount("vann", "Tonle-Sap-2026");
    var laptop = rememberLogin(name, "Tonle-Sap-2026");
    http.perform(get("/api/v1/wallets").cookie(laptop)).andExpect(status().isOk());
    var phone = rememberLogin(name, "Tonle-Sap-2026");
    // Only the newest device stays signed in; the laptop's unexpired tokens are revoked.
    http.perform(get("/api/v1/wallets").cookie(laptop)).andExpect(status().isUnauthorized());
    var laptopRefresh = refresh(cookie(laptop, Tokens.REFRESH));
    assertEquals(401, laptopRefresh.getResponse().getStatus());
    assertTrue(laptopRefresh.getResponse().getContentAsString().contains("SIGNED_IN_ELSEWHERE"));
    http.perform(get("/api/v1/wallets").cookie(phone)).andExpect(status().isOk());
    assertEquals(
        1,
        db.rows(
                "select s.id from auth_sessions s join users u on u.id=s.user_id where"
                    + " u.username=:n and s.revoked_at is null",
                "n",
                name)
            .size());
  }

  @Test
  void forgedOrMisusedTokensAreRejected() throws Exception {
    String name = activeAccount("sophea", "Siem-Reap-2026");
    var c = rememberLogin(name, "Siem-Reap-2026");
    var access = cookie(c, Tokens.ACCESS);
    var parts = access.getValue().split("\\.");
    // Tampered payload: signature no longer matches.
    var forged =
        new jakarta.servlet.http.Cookie(
            Tokens.ACCESS,
            parts[0]
                + "."
                + java.util.Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(
                        ("{\"sub\":\"" + UUID.randomUUID() + "\",\"typ\":\"access\"}")
                            .getBytes())
                + "."
                + parts[2]);
    http.perform(get("/api/v1/wallets").cookie(forged)).andExpect(status().isUnauthorized());
    // A refresh token cannot be used as an access token.
    var misuse = new jakarta.servlet.http.Cookie(Tokens.ACCESS, cookie(c, Tokens.REFRESH).getValue());
    http.perform(get("/api/v1/wallets").cookie(misuse)).andExpect(status().isUnauthorized());
    // Without "keep me signed in" the refresh cookie ends with the browser session.
    var shortLived =
        http.perform(
                post("/api/v1/auth/login")
                    .with(csrf())
                    .contentType("application/json")
                    .content(
                        "{\"identifier\":\"" + name + "\",\"password\":\"Siem-Reap-2026\"}"))
            .andReturn()
            .getResponse()
            .getCookies();
    assertEquals(-1, cookie(shortLived, Tokens.REFRESH).getMaxAge());
  }
}
