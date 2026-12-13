package com.finora;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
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
import com.finora.security.FinoraPrincipal;
import com.finora.security.Tokens;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

/** Finora Bot end to end through the webhook, with the Telegram HTTP API mocked. */
@Testcontainers
@SpringBootTest(
    classes = Finora.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "finora.scheduler-delay=600000",
      "finora.auth-requests-per-minute=1000",
      "finora.jwt.secret=test-only-secret-key-with-at-least-32-bytes",
      "TELEGRAM_ENABLED=true",
      "TELEGRAM_BOT_TOKEN=test-token",
      "TELEGRAM_WEBHOOK_SECRET=test-webhook-secret-123",
      "TELEGRAM_MODE=webhook",
      "TELEGRAM_SCHEDULER_SECRET=test-scheduler-secret-1",
      "TELEGRAM_ADMIN_CHAT_ID=-1009990001",
      "TELEGRAM_ADMIN_SERVICE_ALERTS=true",
      "AUTH_BREACHED_PASSWORD_CHECK=false",
      "AUTH_OTP_HMAC_SECRET=test-only-otp-secret-with-at-least-32-bytes"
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
  FinoraPrincipal principal;
  @Autowired com.finora.security.Passwords passwords;
  static final String PASSWORD = "Glacier-Test-Pass-2026";

  static org.springframework.test.web.servlet.request.RequestPostProcessor as(FinoraPrincipal p) {
    return authentication(new UsernamePasswordAuthenticationToken(p, null, p.authorities()));
  }
  UUID user, wallet;
  long tg;
  com.fasterxml.jackson.databind.JsonNode photos;
  @Autowired com.finora.telegram.TelegramAvatars avatars;

  @BeforeEach
  void setup() {
    photos = json.createObjectNode().put("total_count", 0).set("photos", json.createArrayNode());
    when(api.call(anyString(), any()))
        .thenAnswer(
            inv -> {
              String method = inv.getArgument(0);
              // Profile photo lookups (Finora 1.10) are answered separately and never recorded.
              if (method.equals("getUserProfilePhotos")) return photos;
              if (method.equals("getFile")) return json.createObjectNode().put("file_path", "photos/file_7.jpg");
              @SuppressWarnings("unchecked")
              Map<String, Object> body = inv.getArgument(1) == null ? Map.of() : new HashMap<>((Map<String, Object>) inv.getArgument(1));
              body.put("_method", inv.getArgument(0));
              sent.add(body);
              return json.createObjectNode().put("message_id", 77);
            });
    String name = "owner_" + updates.incrementAndGet();
    user = db.insert(
        "insert into users(username,normalized_username,full_name,password_hash) values(:n,:n,'Dara Sok',:h) returning id",
        "n", name, "h", passwords.hash(PASSWORD));
    identity.seedDefaults(user);
    principal = new FinoraPrincipal(user, name, false, null);
    wallet = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'ABA Bank','BANK_ACCOUNT','USD') returning id", "u", user);
    db.insert("insert into wallets(user_id,name,type,currency) values(:u,'Cash KHR','CASH','KHR') returning id", "u", user);
    db.run("update user_preferences set onboarded=true,default_wallet=:w where user_id=:u", "w", wallet, "u", user);
    db.run("insert into transactions(user_id,type,title,amount,currency,wallet_id,transaction_date) values(:u,'OPENING','Opening',100,'USD',:w,current_date)", "u", user, "w", wallet);
    UUID opening = (UUID) db.row("select id from transactions where user_id=:u", "u", user).get("id");
    db.run("insert into transaction_entries(user_id,transaction_id,wallet_id,signed_amount) values(:u,:t,:w,100)", "u", user, "t", opening, "w", wallet);
    tg = 7_000_000_000L + updates.incrementAndGet(); // beyond 32-bit range on purpose
  }

  // ------------------------------------------------------------------ helpers

  /** Telegram username of the simulated user (null = none). */
  String tgName = "dara_tg";

  Map<String, Object> from(long id) {
    var m = new HashMap<String, Object>(Map.of("id", id, "is_bot", false, "first_name", "Dara", "language_code", "en"));
    if (tgName != null) m.put("username", tgName);
    return m;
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

  /** The verified Telegram link a completed registration creates. */
  void link() throws Exception {
    UUID account = db.insert(
        "insert into telegram_accounts(user_id,telegram_user_id,telegram_chat_id,telegram_username,first_name,verified_at) values(:u,:t,:t,'dara_tg','Dara',now()) returning id",
        "u", user, "t", tg);
    db.run("insert into telegram_preferences(telegram_account_id) values(:a)", "a", account);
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
    http.perform(get("/api/v1/transactions").param("source", "TELEGRAM").with(as(principal)))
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
    http.perform(patch("/api/v1/integrations/telegram/permissions").with(as(principal)).with(csrf())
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
    http.perform(patch("/api/v1/integrations/telegram/permissions").with(as(principal)).with(csrf())
            .contentType("application/json").content("{\"TRANSFERS\":false}"))
        .andExpect(status().isOk());
    press("c:" + later.get("code") + ":" + later.get("version"));
    assertEquals(0, new BigDecimal("90").compareTo(balance()));
    // Unavailable features cannot be switched on.
    http.perform(patch("/api/v1/integrations/telegram/permissions").with(as(principal)).with(csrf())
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
    String name = "alert" + updates.incrementAndGet();
    db.run(
        "insert into users(username,normalized_username,full_name,password_hash) values(:n,:n,'Alert <Tester>',:h)",
        "n", name, "h", passwords.hash("Correct-horse-battery-9"));
    http.perform(post("/api/v1/auth/login").with(csrf()).contentType("application/json")
            .content("{\"username\":\"" + name + "\",\"password\":\"Correct-horse-battery-9\"}"))
        .andExpect(status().isOk());
    for (int i = 0; i < 200 && adminAlerts().stream().noneMatch(t -> t.contains(name)); i++) Thread.sleep(25);
    String alert = adminAlerts().stream().filter(t -> t.contains(name)).findFirst().orElseThrow();
    assertTrue(alert.contains("Finora sign-in") && !alert.contains("@example") && alert.contains("Login time:"), alert);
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
    // Delivered outbox payloads are redacted. Assert the mocked delivery after the test stubs
    // are installed, so startup ordering and background flush timing cannot erase the assertion.
    serviceAlerts.ready(org.mockito.Mockito.mock(org.springframework.boot.context.event.ApplicationReadyEvent.class));
    for (int i = 0; i < 200 && adminAlerts().stream().noneMatch(t -> t.contains("Finora started")); i++) Thread.sleep(25);
    String started = adminAlerts().stream().filter(t -> t.contains("Finora started")).findFirst().orElseThrow();
    assertTrue(started.contains("Startup:"));
    // The stop alert is sent directly during shutdown (called here without closing the context).
    serviceAlerts.stop();
    String stop = adminAlerts().stream().filter(t -> t.contains("Finora stopping")).findFirst().orElseThrow();
    assertTrue(stop.contains("Uptime:") && stop.contains("Environment:") && stop.contains("Time:"), stop);
    serviceAlerts.start();
  }

  @Test
  void groupChatsAreRefusedAndTelegramCannotBeUnlinked() throws Exception {
    link();
    text("Lunch $3.50", "group");
    assertTrue(lastText().contains("private chat"), lastText());
    assertTrue(db.rows("select id from telegram_pending_actions where user_id=:u", "u", user).isEmpty());
    text("Lunch $3.50");
    var p = pending();
    // Telegram is the recovery channel: it cannot be disconnected from the web or the bot.
    http.perform(delete("/api/v1/integrations/telegram/link").with(as(principal)).with(csrf()))
        .andExpect(status().isConflict());
    text("/unlink");
    assertTrue(lastText().contains("recovery channel"), lastText());
    assertEquals("PENDING", db.row("select status from telegram_pending_actions where code=:c", "c", p.get("code")).get("status"));
    // An unlinked Telegram account sees only the welcome.
    db.run("update telegram_accounts set status='DISCONNECTED' where user_id=:u", "u", user);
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

  // ================================================================== Finora 1.7 identity

  jakarta.servlet.http.Cookie reg;

  org.springframework.test.web.servlet.ResultActions call(String method, String path, String body, jakarta.servlet.http.Cookie... cookies) throws Exception {
    var req = (method.equals("GET") ? get(path) : post(path).with(csrf()).contentType("application/json").content(body == null ? "{}" : body));
    for (var c : cookies) if (c != null) req.cookie(c);
    return http.perform(req);
  }

  com.fasterxml.jackson.databind.JsonNode body(org.springframework.test.web.servlet.ResultActions r) throws Exception {
    return json.readTree(r.andReturn().getResponse().getContentAsString());
  }

  /** The last code the bot delivered (from its native copy button). */
  String lastCode() {
    synchronized (sent) {
      for (int i = sent.size() - 1; i >= 0; i--)
        if (sent.get(i).get("reply_markup") instanceof Map<?, ?> m && m.get("inline_keyboard") instanceof List<?> rows
            && !rows.isEmpty() && ((List<?>) rows.getFirst()).getFirst() instanceof Map<?, ?> b && b.get("copy_text") instanceof Map<?, ?> c)
          return String.valueOf(c.get("text"));
    }
    return null;
  }

  void contact(long owner, String phone) throws Exception {
    long id = updates.incrementAndGet();
    deliver(Map.of("update_id", id, "message", Map.of("message_id", id, "from", from(tg), "chat", Map.of("id", tg, "type", "private"),
        "date", 0, "contact", Map.of("phone_number", phone, "first_name", "Dara", "user_id", owner))));
  }

  /** init → returns the deep-link token; keeps the FINORA_REG cookie. */
  String init(String fullName, String username) throws Exception {
    var r = call("POST", "/api/v1/auth/register/init", json.writeValueAsString(Map.of("full_name", fullName, "username", username))).andExpect(status().isOk());
    reg = r.andReturn().getResponse().getCookie("FINORA_REG");
    assertNotNull(reg);
    assertTrue(reg.isHttpOnly());
    String link = body(r).get("deep_link").asText();
    assertTrue(link.startsWith("https://t.me/FinoraPeronalFinanceBot?start=reg_"), link);
    String payload = link.substring(link.indexOf("start=") + 6);
    assertTrue(payload.length() <= 64 && payload.matches("[A-Za-z0-9_-]+"), payload);
    return payload.substring(4);
  }

  String regStatus() throws Exception {
    return body(call("GET", "/api/v1/auth/register/status", null, reg).andExpect(status().isOk())).get("status").asText();
  }

  String regCode() {
    return (String) db.row("select code from auth_registrations where normalized_username=:n order by created_at desc limit 1", "n", tgName.toLowerCase()).get("code");
  }

  @Test
  void registrationThroughTelegramCreatesAVerifiedAccount() throws Exception {
    tgName = "Sok_" + updates.incrementAndGet();
    // Availability and profile validation happen on the server too.
    assertTrue(body(call("POST", "/api/v1/auth/username/check", "{\"username\":\"@" + tgName + "\"}")).get("available").asBoolean());
    assertFalse(body(call("POST", "/api/v1/auth/username/check", "{\"username\":\"" + principal.username() + "\"}")).get("available").asBoolean());
    assertFalse(body(call("POST", "/api/v1/auth/username/check", "{\"username\":\"ab\"}")).get("available").asBoolean());
    call("POST", "/api/v1/auth/register/init", "{\"full_name\":\"D\",\"username\":\"" + tgName + "\"}").andExpect(status().isBadRequest());
    call("POST", "/api/v1/auth/register/init", "{\"full_name\":\"Dara <script>\",\"username\":\"" + tgName + "\"}").andExpect(status().isBadRequest());
    call("POST", "/api/v1/auth/register/init", "{\"full_name\":\"Dara Sok\",\"username\":\"bad name!\"}").andExpect(status().isBadRequest());
    String token = init("សុខ ដារ៉ា", "@" + tgName);
    assertEquals("TELEGRAM_PENDING", regStatus());
    // Stages cannot be skipped.
    call("POST", "/api/v1/auth/register/verify-otp", "{\"code\":\"123456\"}", reg).andExpect(status().isConflict());
    call("POST", "/api/v1/auth/register/complete", "{\"password\":\"Kampot pepper and sea salt\",\"confirm_password\":\"Kampot pepper and sea salt\"}", reg)
        .andExpect(status().isConflict());
    // Another browser (no cookie) cannot see or drive it.
    call("GET", "/api/v1/auth/register/status", null).andExpect(status().isNotFound());

    text("/start reg_" + token);
    assertTrue(lastText().contains("Connect Telegram to Finora"), lastText());
    assertTrue(body(call("GET", "/api/v1/auth/register/status", null, reg)).get("awaiting_confirmation").asBoolean());
    // The link is single-use.
    text("/start reg_" + token);
    assertTrue(lastText().contains("invalid or has expired"), lastText());
    press("ra:y:" + regCode());
    assertEquals("OTP_PENDING", regStatus());
    String code = lastCode();
    assertNotNull(code);
    assertTrue(code.matches("\\d{6}"));
    // The code is never stored or queued in plain text.
    assertTrue(db.rows("select 1 from auth_otp_challenges where otp_hash=:c", "c", code).isEmpty());
    assertTrue(db.rows("select 1 from telegram_outbox where message_data::text like :c", "c", "%" + code + "%").isEmpty());
    // Optional phone: asked with Telegram's own contact button; only the sender's own contact counts.
    assertTrue(sent.stream().anyMatch(m -> String.valueOf(m.get("reply_markup")).contains("request_contact=true")), sent.toString());
    contact(tg + 1, "+85512345678");
    assertEquals("REQUESTED", db.row("select phone_status from auth_registrations where code=:c", "c", regCode()).get("phone_status"));
    contact(tg, "85512345678");
    assertEquals("+85512345678", db.row("select phone_number from auth_registrations where code=:c", "c", regCode()).get("phone_number"));

    var wrong = call("POST", "/api/v1/auth/register/verify-otp", "{\"code\":\"" + (code.equals("000000") ? "111111" : "000000") + "\"}", reg);
    wrong.andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("4 attempts left")));
    call("POST", "/api/v1/auth/register/verify-otp", "{\"code\":\"" + code + "\"}", reg).andExpect(status().isOk());
    assertEquals("OTP_VERIFIED", regStatus());
    // Password rules are enforced by the backend.
    call("POST", "/api/v1/auth/register/complete", "{\"password\":\"short\",\"confirm_password\":\"short\"}", reg).andExpect(status().isBadRequest());
    call("POST", "/api/v1/auth/register/complete", "{\"password\":\"Kampot pepper and sea salt\",\"confirm_password\":\"Kampot pepper and sea sal\"}", reg)
        .andExpect(status().isBadRequest());
    call("POST", "/api/v1/auth/register/complete", "{\"password\":\"passwordpassword\",\"confirm_password\":\"passwordpassword\"}", reg)
        .andExpect(status().isBadRequest());
    var done = call("POST", "/api/v1/auth/register/complete", "{\"password\":\"Kampot pepper and sea salt\",\"confirm_password\":\"Kampot pepper and sea salt\"}", reg)
        .andExpect(status().isOk());
    var result = body(done);
    assertEquals("COMPLETED", result.get("status").asText());
    assertFalse(result.has("recovery_codes"));
    assertNotNull(done.andReturn().getResponse().getCookie(Tokens.ACCESS));
    // A retried completion never creates a second account.
    call("POST", "/api/v1/auth/register/complete", "{\"password\":\"Kampot pepper and sea salt\",\"confirm_password\":\"Kampot pepper and sea salt\"}", reg)
        .andExpect(status().isConflict());
    var u = db.row("select id,username,normalized_username,full_name,email,password_hash,phone_number,phone_number_source,auth_migration_required from users where normalized_username=:n",
        "n", tgName.toLowerCase());
    assertEquals(tgName, u.get("username"));
    assertEquals("សុខ ដារ៉ា", u.get("full_name"));
    assertNull(u.get("email"));
    assertTrue(u.get("password_hash").toString().startsWith("$argon2id$"));
    assertEquals("+85512345678", u.get("phone_number"));
    assertEquals("TELEGRAM_CONTACT", u.get("phone_number_source"));
    assertEquals(Boolean.FALSE, u.get("auth_migration_required"));
    assertEquals(26, db.rows("select id from categories where user_id=:u", "u", u.get("id")).size());
    var link = db.row("select telegram_user_id,verified_at,status from telegram_accounts where user_id=:u", "u", u.get("id"));
    assertEquals(tg, ((Number) link.get("telegram_user_id")).longValue());
    assertNotNull(link.get("verified_at"));
    // The new account signs in with username + password; the bot now serves it.
    call("POST", "/api/v1/auth/login", "{\"username\":\"" + tgName + "\",\"password\":\"Kampot pepper and sea salt\"}").andExpect(status().isOk());
    text("/balance");
    assertFalse(lastText().contains("Welcome to Finora!"), lastText());
  }

  @Test
  void finoraUsernameIsFreeChoiceButTelegramIdentityIsChecked() throws Exception {
    // Any Finora username works, even when it differs from the Telegram username.
    tgName = "tg_" + updates.incrementAndGet();
    String chosen = "my_finora_" + updates.incrementAndGet();
    String token = init("Dara Sok", chosen);
    text("/start reg_" + token);
    assertTrue(lastText().contains("Connect Telegram to Finora") && lastText().contains("<b>" + chosen + "</b>") && !lastText().contains("@" + chosen), lastText());
    press("ra:y:" + db.row("select code from auth_registrations where normalized_username=:n", "n", chosen).get("code"));
    assertEquals("OTP_PENDING", regStatus());
    assertEquals(tgName, body(call("GET", "/api/v1/auth/register/status", null, reg)).get("telegram_username").asText());
    call("POST", "/api/v1/auth/register/cancel", null, reg).andExpect(status().isOk());

    // A Telegram account without a username can register too.
    tg = tg + 100;
    tgName = null;
    String chosen2 = "no_tg_name_" + updates.incrementAndGet();
    text("/start reg_" + init("Dara Sok", chosen2));
    press("ra:y:" + db.row("select code from auth_registrations where normalized_username=:n", "n", chosen2).get("code"));
    assertEquals("OTP_PENDING", regStatus());
    call("POST", "/api/v1/auth/register/cancel", null, reg).andExpect(status().isOk());

    // Group chats can never register.
    tgName = "grp_" + updates.incrementAndGet();
    String token3 = init("Dara Sok", "group_user_" + updates.incrementAndGet());
    text("/start reg_" + token3, "group");
    assertTrue(lastText().contains("private chat"), lastText());
    assertFalse(body(call("GET", "/api/v1/auth/register/status", null, reg)).get("awaiting_confirmation").asBoolean());
    // A Telegram account that already belongs to a Finora account cannot create another.
    link();
    text("/start reg_" + token3);
    assertTrue(lastText().contains("already connected"), lastText());
    assertEquals("TELEGRAM_ALREADY_REGISTERED", body(call("GET", "/api/v1/auth/register/status", null, reg)).get("problem").asText());
    call("POST", "/api/v1/auth/register/cancel", null, reg).andExpect(status().isOk());
    call("GET", "/api/v1/auth/register/status", null, reg).andExpect(status().isGone());
  }

  @Test
  void codesHaveCooldownsAttemptLimitsAndSingleUse() throws Exception {
    tgName = "Code_" + updates.incrementAndGet();
    text("/start reg_" + init("Dara Sok", tgName));
    press("ra:y:" + regCode());
    String first = lastCode();
    // Resend is refused during the cooldown.
    call("POST", "/api/v1/auth/register/resend-otp", null, reg).andExpect(status().isTooManyRequests());
    db.run("update auth_otp_challenges set created_at=created_at-interval '2 minutes' where registration_id=(select id from auth_registrations where code=:c)", "c", regCode());
    call("POST", "/api/v1/auth/register/resend-otp", null, reg).andExpect(status().isOk());
    String second = lastCode();
    // A resent code replaces the old one.
    if (!first.equals(second))
      call("POST", "/api/v1/auth/register/verify-otp", "{\"code\":\"" + first + "\"}", reg).andExpect(status().isUnprocessableEntity());
    // Five wrong attempts end the code, even the correct one afterwards.
    String wrong = second.equals("999999") ? "999998" : "999999";
    for (int i = 0; i < 5; i++) call("POST", "/api/v1/auth/register/verify-otp", "{\"code\":\"" + wrong + "\"}", reg);
    call("POST", "/api/v1/auth/register/verify-otp", "{\"code\":\"" + second + "\"}", reg).andExpect(status().is4xxClientError());
    assertEquals("OTP_PENDING", regStatus());
    // Malformed codes are rejected before counting.
    call("POST", "/api/v1/auth/register/verify-otp", "{\"code\":\"12a456\"}", reg).andExpect(status().isBadRequest());
    // Expired codes fail.
    db.run("update auth_otp_challenges set created_at=created_at-interval '2 minutes' where registration_id=(select id from auth_registrations where code=:c)", "c", regCode());
    call("POST", "/api/v1/auth/register/resend-otp", null, reg).andExpect(status().isOk());
    String third = lastCode();
    db.run("update auth_otp_challenges set expires_at=now()-interval '1 second' where registration_id=(select id from auth_registrations where code=:c)", "c", regCode());
    call("POST", "/api/v1/auth/register/verify-otp", "{\"code\":\"" + third + "\"}", reg).andExpect(status().isGone());
  }

  @Test
  void forgottenPasswordsResetThroughTelegram() throws Exception {
    link();
    // Unknown usernames get the same answer and no code.
    int before = sent.size();
    String generic = body(call("POST", "/api/v1/auth/forgot-password", "{\"username\":\"nobody_at_all\"}").andExpect(status().isOk())).get("message").asText();
    assertEquals(before, sent.size());
    var asked = call("POST", "/api/v1/auth/forgot-password", "{\"username\":\"" + principal.username() + "\"}").andExpect(status().isOk());
    assertEquals(generic, body(asked).get("message").asText());
    var resetCookie = asked.andReturn().getResponse().getCookie("FINORA_RESET");
    String code = lastCode();
    assertNotNull(code);
    // The code only works from the browser that asked for it.
    call("POST", "/api/v1/auth/reset-password/verify", "{\"username\":\"" + principal.username() + "\",\"code\":\"" + code + "\"}")
        .andExpect(status().isGone());
    var verified = call("POST", "/api/v1/auth/reset-password/verify", "{\"username\":\"" + principal.username() + "\",\"code\":\"" + code + "\"}", resetCookie)
        .andExpect(status().isOk());
    var auth = verified.andReturn().getResponse().getCookie("FINORA_RESET_AUTH");
    // A registration code can never be used here and vice versa (purpose-bound), and codes are single-use.
    call("POST", "/api/v1/auth/reset-password/verify", "{\"username\":\"" + principal.username() + "\",\"code\":\"" + code + "\"}", resetCookie)
        .andExpect(status().isGone());
    var session = call("POST", "/api/v1/auth/login", "{\"username\":\"" + principal.username() + "\",\"password\":\"" + PASSWORD + "\"}")
        .andReturn().getResponse().getCookie(Tokens.ACCESS);
    call("POST", "/api/v1/auth/reset-password/complete", "{\"password\":\"Bokor mountain sunrise\",\"confirm_password\":\"Bokor mountain sunrise\"}", auth)
        .andExpect(status().isOk());
    // Every session ends; no automatic sign-in; the reset authorization is single-use.
    http.perform(get("/api/v1/wallets").cookie(session)).andExpect(status().isUnauthorized());
    call("POST", "/api/v1/auth/reset-password/complete", "{\"password\":\"Another sunrise over Bokor\",\"confirm_password\":\"Another sunrise over Bokor\"}", auth)
        .andExpect(status().isGone());
    call("POST", "/api/v1/auth/login", "{\"username\":\"" + principal.username() + "\",\"password\":\"Bokor mountain sunrise\"}").andExpect(status().isOk());

  }

  @Test
  void existingAccountsMigrateKeepingTheirIdAndData() throws Exception {
    // A pre-1.7 account: legacy BCrypt password, no Telegram, data of its own.
    db.run("update users set password_hash=:h,auth_migration_required=true where id=:u", "h",
        new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode("old-password-1"), "u", user);
    int transactions = db.rows("select id from transactions where user_id=:u", "u", user).size();
    var login = call("POST", "/api/v1/auth/login", "{\"username\":\"" + principal.username() + "\",\"password\":\"old-password-1\"}").andExpect(status().isOk());
    assertTrue(body(login).get("migration_required").asBoolean());
    var session = login.andReturn().getResponse().getCookie(Tokens.ACCESS);
    http.perform(get("/api/v1/wallets").cookie(session)).andExpect(status().isForbidden());
    http.perform(get("/api/v1/auth/me").cookie(session)).andExpect(jsonPath("$.migration_required").value(true));
    // New sign-ups are not possible from a session that must migrate.
    tgName = "Mig_" + updates.incrementAndGet();
    var started = call("POST", "/api/v1/auth/migration/init", "{\"username\":\"" + tgName + "\"}", session).andExpect(status().isOk());
    reg = started.andReturn().getResponse().getCookie("FINORA_REG");
    String token = body(started).get("deep_link").asText().split("start=mig_")[1];
    text("/start mig_" + token);
    assertTrue(lastText().contains("Verify your Finora account"), lastText());
    press("ra:y:" + regCode());
    String code = lastCode();
    call("POST", "/api/v1/auth/migration/verify-otp", "{\"code\":\"" + code + "\"}", reg, session).andExpect(status().isOk());
    var done = call("POST", "/api/v1/auth/migration/complete", "{\"password\":\"Phnom Penh riverside walk\",\"confirm_password\":\"Phnom Penh riverside walk\"}", reg, session)
        .andExpect(status().isOk());
    assertEquals("COMPLETED", body(done).get("status").asText());
    // Same user id, same data, now verified through Telegram with a native username.
    var u = db.row("select id,username,auth_migration_required,password_hash from users where id=:u", "u", user);
    assertEquals(tgName, u.get("username"));
    assertEquals(Boolean.FALSE, u.get("auth_migration_required"));
    assertTrue(u.get("password_hash").toString().startsWith("$argon2id$"));
    assertEquals(transactions, db.rows("select id from transactions where user_id=:u", "u", user).size());
    assertEquals(1, db.rows("select id from users where normalized_username=:n", "n", tgName.toLowerCase()).size());
    assertEquals(tg, ((Number) db.row("select telegram_user_id from telegram_accounts where user_id=:u and status='CONNECTED'", "u", user).get("telegram_user_id")).longValue());
    // The old password is gone; the new one works and reaches financial data.
    call("POST", "/api/v1/auth/login", "{\"username\":\"" + tgName + "\",\"password\":\"old-password-1\"}").andExpect(status().isUnauthorized());
    var fresh = call("POST", "/api/v1/auth/login", "{\"username\":\"" + tgName + "\",\"password\":\"Phnom Penh riverside walk\"}").andExpect(status().isOk())
        .andReturn().getResponse().getCookie(Tokens.ACCESS);
    http.perform(get("/api/v1/wallets").cookie(fresh)).andExpect(status().isOk());
  }

  static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 0, 16, 'J', 'F', 'I', 'F', 0, 1};

  @Test
  void telegramProfilePhotoBecomesTheAvatarAndCanBeTurnedOff() throws Exception {
    link();
    photos = json.readTree(
        """
        {"total_count":1,"photos":[[{"file_id":"small","file_unique_id":"s1","width":90,"height":90},
          {"file_id":"mid","file_unique_id":"m1","width":320,"height":320},
          {"file_id":"big","file_unique_id":"b1","width":640,"height":640}]]}
        """);
    when(api.download(eq("photos/file_7.jpg"), anyInt())).thenReturn(JPEG);
    avatars.refresh(user);
    // The smallest size of at least 160px is stored, never Telegram's URL.
    assertEquals("m1", db.row("select telegram_file_unique_id from user_avatars where user_id=:u", "u", user).get("telegram_file_unique_id"));
    verify(api).call(eq("getFile"), eq(Map.of("file_id", "mid")));
    var r = http.perform(get("/api/v1/account/avatar").with(as(principal))).andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "image/jpeg")).andReturn().getResponse();
    assertArrayEquals(JPEG, r.getContentAsByteArray());
    assertTrue(r.getHeader("Cache-Control").contains("private"));
    http.perform(get("/api/v1/auth/me").with(as(principal)))
        .andExpect(jsonPath("$.avatar_version").isNumber()).andExpect(jsonPath("$.use_telegram_photo").value(true));
    // Same photo again: nothing is downloaded a second time.
    avatars.refresh(user);
    verify(api, times(1)).download(anyString(), anyInt());
    // Not an image: never stored.
    photos = json.readTree("{\"total_count\":1,\"photos\":[[{\"file_id\":\"x\",\"file_unique_id\":\"x1\",\"width\":200,\"height\":200}]]}");
    when(api.download(eq("photos/file_7.jpg"), anyInt())).thenReturn("<html>nope</html>".getBytes());
    avatars.refresh(user);
    assertEquals("m1", db.row("select telegram_file_unique_id from user_avatars where user_id=:u", "u", user).get("telegram_file_unique_id"));
    // Opting out deletes the copy and stops further fetches.
    http.perform(patch("/api/v1/account/avatar-preference").with(as(principal)).with(csrf())
            .contentType("application/json").content("{\"use_telegram_photo\":false}"))
        .andExpect(status().isOk());
    http.perform(get("/api/v1/account/avatar").with(as(principal))).andExpect(status().isNotFound());
    assertTrue(db.rows("select 1 from user_avatars where user_id=:u", "u", user).isEmpty());
    avatars.refresh(user);
    assertTrue(db.rows("select 1 from user_avatars where user_id=:u", "u", user).isEmpty());
    // A user removing their Telegram photo removes ours too.
    db.run("update users set use_telegram_photo=true where id=:u", "u", user);
    photos = json.createObjectNode().put("total_count", 0).set("photos", json.createArrayNode());
    db.run("insert into user_avatars(user_id,content,content_type,telegram_file_unique_id) values(:u,:c,'image/jpeg','m1')", "u", user, "c", JPEG);
    avatars.refresh(user);
    assertTrue(db.rows("select 1 from user_avatars where user_id=:u", "u", user).isEmpty());
    // Personal users cannot read anyone's photo through the administrator API.
    http.perform(get("/api/v1/admin/users/" + user + "/avatar").with(as(principal))).andExpect(status().isForbidden());
  }

  @Test
  void linkedUsersTelegramProfileIsTrackedAndPhoneCanBeShared() throws Exception {
    link();
    // A changed Telegram username/name is stored (display only) and audited.
    tgName = "renamed_" + updates.incrementAndGet();
    text("/help");
    assertEquals(tgName, db.row("select telegram_username from telegram_accounts where user_id=:u", "u", user).get("telegram_username"));
    var audit = db.rows("select details::text d from audit_logs where user_id=:u and action='TELEGRAM_PROFILE_UPDATED'", "u", user);
    assertFalse(audit.isEmpty());
    assertTrue(audit.getLast().get("d").toString().contains(tgName), audit.toString());
    // /phone offers Telegram's share-contact button; only the user's own contact is saved.
    text("/phone");
    assertTrue(sent.stream().anyMatch(m -> String.valueOf(m.get("reply_markup")).contains("request_contact=true")));
    contact(tg + 5, "+85598765432");
    assertNull(db.row("select phone_number from users where id=:u", "u", user).get("phone_number"));
    contact(tg, "85598765432");
    var u = db.row("select phone_number,phone_number_source from users where id=:u", "u", user);
    assertEquals("+85598765432", u.get("phone_number"));
    assertEquals("TELEGRAM_CONTACT", u.get("phone_number_source"));
    http.perform(get("/api/v1/auth/me").with(as(principal))).andExpect(jsonPath("$.has_phone").value(true));
  }

  @Test
  void financialHealthMenuAndPurchaseSimulationUsePrivateLinkedAccount() throws Exception {
    link();
    text("/health");
    assertTrue(lastText().contains("Financial Health"),lastText());
    text("/healthscore");
    assertTrue(lastText().contains("Score breakdown"),lastText());
    var count=db.rows("select id from transactions where user_id=:u","u",user).size();
    text("/healthsimulate");
    assertTrue(lastText().contains("purchase amount"),lastText());
    text("0");
    assertTrue(lastText().contains("Illustrative score"),lastText());
    text("/healthsimulate");
    var state=db.row("""
        select c.state_data->>'nonce' nonce from telegram_conversations c
        join telegram_accounts a on a.id=c.telegram_account_id where a.user_id=:u
        ""","u",user);
    String button="hs:"+state.get("nonce")+":income";
    press(button);
    assertTrue(lastText().contains("Increase monthly income"),lastText());
    text("20");
    assertTrue(lastText().contains("Illustrative score"),lastText());
    press(button);
    assertTrue(lastText().contains("has expired"),lastText());
    assertEquals(count,db.rows("select id from transactions where user_id=:u","u",user).size());
    text("/health","group");
    assertTrue(lastText().contains("private chat"),lastText());
  }
}
