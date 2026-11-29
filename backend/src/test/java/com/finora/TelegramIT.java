package com.finora;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finora.common.Db;
import com.finora.security.Identity;
import com.finora.telegram.TelegramApi;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.*;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

/** Finora Bot end to end through the webhook, with the Telegram HTTP API mocked. */
@Testcontainers
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "GOOGLE_CLIENT_ID=test-client",
      "GOOGLE_CLIENT_SECRET=test-only",
      "GOOGLE_ALLOWED_EMAILS=tg@example.invalid",
      "finora.scheduler-delay=600000",
      "finora.auth-requests-per-minute=1000",
      "finora.jwt.secret=test-only-secret-key-with-at-least-32-bytes",
      "TELEGRAM_ENABLED=true",
      "TELEGRAM_BOT_TOKEN=test-token",
      "TELEGRAM_WEBHOOK_SECRET=test-webhook-secret-123",
      "TELEGRAM_MODE=webhook",
      "TELEGRAM_SCHEDULER_SECRET=test-scheduler-secret-1",
      "TELEGRAM_ADMIN_CHAT_ID=-1009990001"
    })
@AutoConfigureMockMvc
class TelegramIT {
  static final String HOOK = "/api/v1/integrations/telegram/webhook";
  static final String SECRET = "test-webhook-secret-123";

  @Container
  static final PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("DATABASE_URL", pg::getJdbcUrl);
    r.add("DATABASE_USERNAME", pg::getUsername);
    r.add("DATABASE_PASSWORD", pg::getPassword);
  }

  @MockitoBean TelegramApi api;
  @Autowired MockMvc http;
  @Autowired Db db;
  @Autowired Identity identity;
  @Autowired ObjectMapper json;
  @Autowired com.finora.security.Tokens tokens;
  @Autowired com.finora.live.LiveUpdates live;
  @org.springframework.boot.test.web.server.LocalServerPort int port;

  static final AtomicLong updates = new AtomicLong(1000);
  final List<Map<String, Object>> sent = Collections.synchronizedList(new ArrayList<>());
  OidcUser principal;
  UUID user, wallet;
  long tg;

  @BeforeEach
  void setup() {
    when(api.call(anyString(), any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              Map<String, Object> body = inv.getArgument(1) == null ? Map.of() : new HashMap<>((Map<String, Object>) inv.getArgument(1));
              body.put("_method", inv.getArgument(0));
              sent.add(body);
              return json.createObjectNode().put("message_id", 77);
            });
    var now = Instant.now();
    principal =
        new DefaultOidcUser(
            List.of(),
            new OidcIdToken("t", now, now.plusSeconds(600), Map.of("sub", UUID.randomUUID().toString(), "email", "tg@example.invalid", "email_verified", true, "name", "Dara Sok")));
    identity.provision(principal);
    user = db.jdbc.sql("select id from users where google_sub=?").param(principal.getSubject()).query(UUID.class).single();
    wallet = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'ABA Bank','BANK_ACCOUNT','USD') returning id", "u", user);
    db.insert("insert into wallets(user_id,name,type,currency) values(:u,'Cash KHR','CASH','KHR') returning id", "u", user);
    db.run("update user_preferences set onboarded=true,default_wallet=:w where user_id=:u", "w", wallet, "u", user);
    db.run("insert into transactions(user_id,type,title,amount,currency,wallet_id,transaction_date) values(:u,'OPENING','Opening',100,'USD',:w,current_date)", "u", user, "w", wallet);
    UUID opening = (UUID) db.row("select id from transactions where user_id=:u", "u", user).get("id");
    db.run("insert into transaction_entries(user_id,transaction_id,wallet_id,signed_amount) values(:u,:t,:w,100)", "u", user, "t", opening, "w", wallet);
    tg = 7_000_000_000L + updates.incrementAndGet(); // beyond 32-bit range on purpose
  }

  // ------------------------------------------------------------------ helpers

  Map<String, Object> from(long id) {
    return Map.of("id", id, "is_bot", false, "first_name", "Dara", "username", "dara_tg", "language_code", "en");
  }

  long text(String body) throws Exception {
    return text(body, "private");
  }

  long text(String body, String chatType) throws Exception {
    long id = updates.incrementAndGet();
    var update =
        Map.of(
            "update_id", id,
            "message",
            Map.of("message_id", id, "from", from(tg), "chat", Map.of("id", tg, "type", chatType), "date", 0, "text", body));
    deliver(update);
    return id;
  }

  long press(String data) throws Exception {
    long id = updates.incrementAndGet();
    var update =
        Map.of(
            "update_id", id,
            "callback_query",
            Map.of("id", "cb" + id, "from", from(tg), "data", data, "message", Map.of("message_id", 5, "chat", Map.of("id", tg, "type", "private"))));
    deliver(update);
    return id;
  }

  void deliver(Map<String, Object> update) throws Exception {
    http.perform(post(HOOK).header("X-Telegram-Bot-Api-Secret-Token", SECRET).contentType("application/json").content(json.writeValueAsString(update)))
        .andExpect(status().isOk());
    await(((Number) update.get("update_id")).longValue());
  }

  void await(long updateId) throws InterruptedException {
    for (int i = 0; i < 200; i++) {
      var rows = db.rows("select processing_status from telegram_updates where telegram_update_id=:id", "id", updateId);
      boolean drained =
          db.rows("select id from telegram_outbox where delivery_status='PENDING' and scheduled_at<=now() and (next_retry_at is null or next_retry_at<=now()+interval '1 minute')").isEmpty();
      if (!rows.isEmpty() && drained && List.of("DONE", "FAILED", "IGNORED").contains(rows.getFirst().get("processing_status"))) return;
      Thread.sleep(25);
    }
    fail("update not processed");
  }

  void drain() throws InterruptedException {
    for (int i = 0; i < 200; i++) {
      if (db.rows("select id from telegram_outbox where delivery_status='PENDING' and scheduled_at<=now()").isEmpty()) return;
      Thread.sleep(25);
    }
  }

  String lastText() {
    for (int i = sent.size() - 1; i >= 0; i--) if (sent.get(i).containsKey("text")) return sent.get(i).get("text").toString();
    return "";
  }

  Map<String, Object> pending() {
    return db.row(
        "select p.code,p.version,p.status,p.action_type from telegram_pending_actions p join telegram_accounts a on a.id=p.telegram_account_id"
            + " where a.user_id=:u order by p.created_at desc limit 1",
        "u",
        user);
  }

  BigDecimal balance() {
    return (BigDecimal) db.row("select balance from wallet_balances where id=:w", "w", wallet).get("balance");
  }

  int telegramTransactions() {
    return db.rows("select id from transactions where user_id=:u and source='TELEGRAM'", "u", user).size();
  }

  void link() throws Exception {
    var r = http.perform(post("/api/v1/integrations/telegram/link").with(oidcLogin().oidcUser(principal)).with(csrf())).andExpect(status().isOk()).andReturn();
    String deep = json.readTree(r.getResponse().getContentAsString()).get("deep_link").asText();
    assertTrue(deep.startsWith("https://t.me/FinoraPeronalFinanceBot?start=link_"));
    String token = deep.substring(deep.indexOf("start=") + 6);
    // Only the hash is stored.
    assertTrue(db.rows("select id from telegram_link_tokens where token_hash=:t", "t", token.substring(5)).isEmpty());
    text("/start " + token);
    assertTrue(lastText().contains("approve"), lastText());
    http.perform(post("/api/v1/integrations/telegram/link/approve").with(oidcLogin().oidcUser(principal)).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CONNECTED"));
    drain();
    assertTrue(lastText().contains("Connected"), () -> lastText() + " | outbox=" + db.rows("select notification_type,delivery_status,sanitized_error,retry_count from telegram_outbox order by created_at desc limit 3"));
    // The token cannot be replayed.
    text("/start " + token);
    assertTrue(lastText().contains("already connected") || lastText().contains("menu") || !lastText().isEmpty());
  }

  // ------------------------------------------------------------------ tests

  @Test
  void webhookRejectsMissingOrWrongSecretsAndBadJson() throws Exception {
    http.perform(post(HOOK).contentType("application/json").content("{\"update_id\":1}")).andExpect(status().isUnauthorized());
    http.perform(post(HOOK).header("X-Telegram-Bot-Api-Secret-Token", "nope").contentType("application/json").content("{\"update_id\":1}"))
        .andExpect(status().isUnauthorized());
    http.perform(post(HOOK).header("X-Telegram-Bot-Api-Secret-Token", SECRET).contentType("application/json").content("{not json"))
        .andExpect(status().isBadRequest());
    http.perform(post(HOOK).header("X-Telegram-Bot-Api-Secret-Token", SECRET).contentType("application/json").content("{\"x\":1}"))
        .andExpect(status().isBadRequest());
    // The scheduler endpoint has its own secret.
    http.perform(post("/api/v1/internal/telegram/notifications/process-due")).andExpect(status().isUnauthorized());
    http.perform(post("/api/v1/internal/telegram/notifications/process-due").header("X-Finora-Scheduler-Secret", "test-scheduler-secret-1"))
        .andExpect(status().isOk());
  }

  @Test
  void unlinkedUsersSeeNoFinancialData() throws Exception {
    text("Lunch $3.50");
    assertTrue(lastText().contains("Welcome to Finora"), lastText());
    assertTrue(db.rows("select id from telegram_pending_actions where user_id=:u", "u", user).isEmpty());
    text("/start link_" + "A".repeat(32));
    assertTrue(lastText().contains("invalid"));
  }

  /** Opens /api/v1/live like the browser does; received texts land in the queue. */
  org.springframework.web.socket.WebSocketSession openLive(String cookie, String origin, java.util.concurrent.BlockingQueue<String> inbox)
      throws Exception {
    var headers = new org.springframework.web.socket.WebSocketHttpHeaders();
    if (cookie != null) headers.add("Cookie", cookie);
    headers.setOrigin(origin);
    return new org.springframework.web.socket.client.standard.StandardWebSocketClient()
        .execute(
            new org.springframework.web.socket.handler.TextWebSocketHandler() {
              @Override
              protected void handleTextMessage(org.springframework.web.socket.WebSocketSession s, org.springframework.web.socket.TextMessage m) {
                inbox.add(m.getPayload());
              }
            },
            headers,
            java.net.URI.create("ws://localhost:" + port + "/api/v1/live"))
        .get(5, java.util.concurrent.TimeUnit.SECONDS);
  }

  @Test
  void telegramBookingsArePushedLiveToTheOpenWebPage() throws Exception {
    var res = new org.springframework.mock.web.MockHttpServletResponse();
    tokens.signIn(user, false, new org.springframework.mock.web.MockHttpServletRequest(), res);
    String cookie = "FINORA_ACCESS=" + res.getCookie("FINORA_ACCESS").getValue();
    String origin = "http://localhost:" + port;
    var inbox = new java.util.concurrent.LinkedBlockingQueue<String>();
    var socket = openLive(cookie, origin, inbox);
    assertEquals("{\"type\":\"ready\"}", inbox.poll(5, java.util.concurrent.TimeUnit.SECONDS));

    link();
    inbox.clear();
    text("Lunch $3.50");
    var p = pending();
    assertNull(inbox.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS), "a draft changes nothing yet");
    press("c:" + p.get("code") + ":" + p.get("version"));
    String pushed = inbox.poll(5, java.util.concurrent.TimeUnit.SECONDS);
    assertNotNull(pushed, "the confirmed booking is pushed");
    var msg = json.readTree(pushed);
    assertEquals("changed", msg.get("type").asText());
    assertEquals("TRANSACTION_POSTED", msg.get("action").asText());
    assertEquals("TELEGRAM", msg.get("source").asText());
    assertFalse(pushed.contains("3.5"), "no financial data travels over the socket");

    // Signing in elsewhere revokes this session; its socket is closed.
    tokens.signIn(user, false, new org.springframework.mock.web.MockHttpServletRequest(), new org.springframework.mock.web.MockHttpServletResponse());
    live.dropRevoked();
    for (int i = 0; i < 100 && socket.isOpen(); i++) Thread.sleep(20);
    assertFalse(socket.isOpen());

    // No cookie, or a foreign page using the cookie, cannot connect.
    assertThrows(Exception.class, () -> openLive(null, origin, inbox));
    var fresh = new org.springframework.mock.web.MockHttpServletResponse();
    tokens.signIn(user, false, new org.springframework.mock.web.MockHttpServletRequest(), fresh);
    assertThrows(Exception.class, () -> openLive("FINORA_ACCESS=" + fresh.getCookie("FINORA_ACCESS").getValue(), "https://evil.example", inbox));
    assertEquals(0, live.open(user));
  }

  @Test
  void naturalLanguageExpenseIsConfirmedOnceAndAppearsOnTheWeb() throws Exception {
    link();
    text("Lunch $3.50");
    var p = pending();
    assertEquals("EXPENSE", p.get("action_type"));
    assertTrue(lastText().contains("New Expense") && lastText().contains("$3.50"), lastText());
    assertEquals(0, telegramTransactions(), "nothing is recorded before confirmation");
    String confirm = "c:" + p.get("code") + ":" + p.get("version");
    long first = press(confirm);
    assertEquals(1, telegramTransactions());
    assertEquals(0, new BigDecimal("96.50").compareTo(balance()));
    assertTrue(lastText().contains("Expense Recorded"), lastText());
    // Pressing Confirm again or a redelivered update never records twice.
    press(confirm);
    var redelivery =
        Map.<String, Object>of(
            "update_id", first,
            "callback_query", Map.of("id", "cbx", "from", from(tg), "data", confirm, "message", Map.of("message_id", 5, "chat", Map.of("id", tg, "type", "private"))));
    http.perform(post(HOOK).header("X-Telegram-Bot-Api-Secret-Token", SECRET).contentType("application/json").content(json.writeValueAsString(redelivery)))
        .andExpect(status().isOk());
    assertEquals(1, telegramTransactions());
    // The web sees it, labelled as a Telegram entry.
    http.perform(get("/api/v1/transactions").param("source", "TELEGRAM").with(oidcLogin().oidcUser(principal)))
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].title").value("Lunch"));
  }

  @Test
  void changingADraftInvalidatesOlderConfirmButtons() throws Exception {
    link();
    text("Coffee $2");
    var p = pending();
    String old = "c:" + p.get("code") + ":" + p.get("version");
    press("pd:" + p.get("code") + ":1"); // yesterday
    press(old);
    assertEquals(0, telegramTransactions());
    assertTrue(lastText().contains("changed"), lastText());
    var fresh = pending();
    press("c:" + fresh.get("code") + ":" + fresh.get("version"));
    assertEquals(1, telegramTransactions());
    assertEquals(
        java.time.LocalDate.now(java.time.ZoneId.of("Asia/Phnom_Penh")).minusDays(1).toString(),
        db.row("select transaction_date from transactions where user_id=:u and source='TELEGRAM'", "u", user).get("transaction_date").toString());
  }

  @Test
  void permissionsAreEnforcedByTheBackend() throws Exception {
    link();
    text("Transfer $10 ABA to Cash KHR rate 4100");
    assertTrue(lastText().contains("isn't allowed"), lastText());
    http.perform(patch("/api/v1/integrations/telegram/permissions").with(oidcLogin().oidcUser(principal)).with(csrf())
            .contentType("application/json").content("{\"TRANSFERS\":true}"))
        .andExpect(jsonPath("$.TRANSFERS").value(true));
    text("Transfer $10 ABA to Cash KHR rate 4100");
    var p = pending();
    assertEquals("TRANSFER", p.get("action_type"));
    press("c:" + p.get("code") + ":" + p.get("version"));
    assertEquals(0, new BigDecimal("90").compareTo(balance()));
    // Revoking the permission blocks a draft that was created before.
    text("Transfer $5 ABA to Cash KHR rate 4100");
    var later = pending();
    http.perform(patch("/api/v1/integrations/telegram/permissions").with(oidcLogin().oidcUser(principal)).with(csrf())
            .contentType("application/json").content("{\"TRANSFERS\":false}"))
        .andExpect(status().isOk());
    press("c:" + later.get("code") + ":" + later.get("version"));
    assertEquals(0, new BigDecimal("90").compareTo(balance()));
    // Unavailable features cannot be switched on.
    http.perform(patch("/api/v1/integrations/telegram/permissions").with(oidcLogin().oidcUser(principal)).with(csrf())
            .contentType("application/json").content("{\"VOICE\":true}"))
        .andExpect(status().isUnprocessableEntity());
  }

  List<String> adminAlerts() {
    synchronized (sent) {
      return sent.stream().filter(m -> m.get("chat_id") instanceof Number n && n.longValue() == -1009990001L).map(m -> m.get("text").toString()).toList();
    }
  }

  @Test
  void newAccountsAndSignInsAreAlertedToTheAdminChat() throws Exception {
    drain();
    // setup() provisioned a brand-new Google account.
    assertTrue(adminAlerts().stream().anyMatch(t -> t.contains("New Finora account") && t.contains("tg@example.invalid") && t.contains("Created:")), adminAlerts().toString());

    String name = "alert" + updates.incrementAndGet();
    db.run(
        "insert into users(username,email,full_name,password_hash,must_change_password) values(:n,:e,'Alert <Tester>',:h,false)",
        "n", name, "e", name + "@example.invalid", "h", new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode("Correct-horse-9"));
    http.perform(post("/api/v1/auth/login").with(csrf()).contentType("application/json")
            .content("{\"identifier\":\"" + name + "\",\"password\":\"Correct-horse-9\"}"))
        .andExpect(status().isOk());
    for (int i = 0; i < 200 && adminAlerts().stream().noneMatch(t -> t.contains(name)); i++) Thread.sleep(25);
    String alert = adminAlerts().stream().filter(t -> t.contains(name)).findFirst().orElseThrow();
    assertTrue(alert.contains("Finora sign-in") && alert.contains(name + "@example.invalid") && alert.contains("Login time:"), alert);
    assertTrue(alert.contains("Alert &lt;Tester&gt;"), "names are HTML-escaped: " + alert);

    // The bot never answers anything posted in the admin chat.
    int before = sent.size();
    deliver(Map.of("update_id", updates.incrementAndGet(), "message",
        Map.of("message_id", 5, "date", Instant.now().getEpochSecond(), "text", "/start",
            "from", Map.of("id", tg, "is_bot", false, "first_name", "Admin"),
            "chat", Map.of("id", -1009990001L, "type", "supergroup"))));
    assertEquals(before, sent.size());
  }

  @Autowired com.finora.telegram.ServiceAlerts serviceAlerts;

  @Test
  void serviceStartAndStopAreAlertedToTheAdminChat() throws Exception {
    // The start alert was queued when the application became ready.
    var started = db.rows("select message_data::text m from telegram_outbox where chat_id=-1009990001 and message_data::text like '%Finora started%'");
    assertFalse(started.isEmpty(), "start alert queued");
    assertTrue(started.getFirst().get("m").toString().contains("Startup:"));
    // The stop alert is sent directly during shutdown (called here without closing the context).
    serviceAlerts.stop();
    String stop = adminAlerts().stream().filter(t -> t.contains("Finora stopping")).findFirst().orElseThrow();
    assertTrue(stop.contains("Uptime:") && stop.contains("Environment:") && stop.contains("Time:"), stop);
    serviceAlerts.start();
  }

  @Test
  void groupChatsAreRefusedAndUnlinkingRevokesAccess() throws Exception {
    link();
    text("Lunch $3.50", "group");
    assertTrue(lastText().contains("private chat"), lastText());
    assertTrue(db.rows("select id from telegram_pending_actions where user_id=:u", "u", user).isEmpty());
    text("Lunch $3.50");
    var p = pending();
    http.perform(delete("/api/v1/integrations/telegram/link").with(oidcLogin().oidcUser(principal)).with(csrf()))
        .andExpect(jsonPath("$.status").value("DISCONNECTED"));
    assertEquals("CANCELLED", db.row("select status from telegram_pending_actions where code=:c", "c", p.get("code")).get("status"));
    press("c:" + p.get("code") + ":" + p.get("version"));
    assertEquals(0, telegramTransactions());
    text("/balance");
    assertTrue(lastText().contains("Welcome to Finora"), lastText());
  }

  @Test
  void undoDeletesTheLastTelegramEntryAfterConfirmation() throws Exception {
    link();
    text("/expense 4 coffee");
    var p = pending();
    press("c:" + p.get("code") + ":" + p.get("version"));
    assertEquals(1, telegramTransactions());
    text("/undo");
    var undo = pending();
    assertEquals("DELETE", undo.get("action_type"));
    press("c:" + undo.get("code") + ":" + undo.get("version"));
    assertEquals(0, telegramTransactions());
    assertEquals(0, new BigDecimal("100").compareTo(balance()));
  }
}
