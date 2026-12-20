package com.finora;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finora.admin.AdminProvisioning;
import com.finora.common.Db;
import com.finora.security.FinoraPrincipal;
import com.finora.security.Identity;
import com.finora.security.Passwords;
import com.finora.security.Tokens;
import com.finora.telegram.TelegramApi;
import com.finora.transaction.Ledger;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

/** Finora 1.8: RBAC, administrator sign-in, user management and the read-only financial boundary. */
@Testcontainers
@SpringBootTest(
    properties = {
      "finora.scheduler-delay=600000",
      "finora.auth-requests-per-minute=1000",
      "finora.jwt.secret=test-only-secret-key-with-at-least-32-bytes",
      "AUTH_BREACHED_PASSWORD_CHECK=false",
      "AUTH_OTP_HMAC_SECRET=test-only-otp-secret-with-at-least-32-bytes",
      "TELEGRAM_ENABLED=true",
      "TELEGRAM_BOT_TOKEN=test-token",
      "TELEGRAM_WEBHOOK_SECRET=test-webhook-secret-123",
      "TELEGRAM_MODE=webhook",
      "FINORA_ADMIN_ANALYTICS_CACHE_TTL_SECONDS=0",
      "AUTH_OTP_RESEND_COOLDOWN_SECONDS=0",
      "AUTH_OTP_MAX_SENDS_PER_HOUR=100"
    })
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AdminIT {
  @Container static final PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("DATABASE_URL", pg::getJdbcUrl);
    r.add("DATABASE_USERNAME", pg::getUsername);
    r.add("DATABASE_PASSWORD", pg::getPassword);
  }

  static final String PW = "Admin-Test-Password-2026";
  static final AtomicLong seq = new AtomicLong(100);

  @MockitoBean TelegramApi api;
  @Autowired MockMvc http;
  @Autowired Db db;
  @Autowired ObjectMapper json;
  @Autowired Passwords passwords;
  @Autowired Identity identity;
  @Autowired AdminProvisioning provisioning;
  @Autowired Ledger ledger;

  final List<Map<String, Object>> sent = Collections.synchronizedList(new ArrayList<>());
  static UUID admin;
  static String adminName;

  @BeforeEach
  void mockTelegram() {
    when(api.call(anyString(), any())).thenAnswer(inv -> {
      if ("getUserProfilePhotos".equals(inv.getArgument(0)))
        return json.createObjectNode().put("total_count", 0).set("photos", json.createArrayNode());
      @SuppressWarnings("unchecked")
      Map<String, Object> body = inv.getArgument(1) == null ? Map.of() : new HashMap<>((Map<String, Object>) inv.getArgument(1));
      sent.add(body);
      return json.createObjectNode().put("message_id", 1);
    });
  }

  // ------------------------------------------------------------------ helpers

  UUID user(String prefix, boolean telegram) {
    String name = prefix + seq.incrementAndGet();
    UUID id = db.insert(
        "insert into users(username,normalized_username,full_name,password_hash) values(:n,:n,'Test Person',:h) returning id",
        "n", name, "h", passwords.hash(PW));
    identity.seedDefaults(id);
    if (telegram) {
      long tg = 8_000_000_000L + seq.incrementAndGet();
      UUID a = db.insert(
          "insert into telegram_accounts(user_id,telegram_user_id,telegram_chat_id,telegram_username,first_name,verified_at) values(:u,:t,:t,:n,'T',now()) returning id",
          "u", id, "t", tg, "n", name);
      db.run("insert into telegram_preferences(telegram_account_id) values(:a)", "a", a);
    }
    return id;
  }

  UUID cat(UUID user, String type) {
    return (UUID) db.row("select id from categories where user_id=:u and type=:t limit 1", "u", user, "t", type).get("id");
  }

  String username(UUID id) {
    return (String) db.row("select username from users where id=:u", "u", id).get("username");
  }

  ResultActions post(String path, Object body, Cookie... cookies) throws Exception {
    var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
        .with(csrf()).contentType("application/json").content(json.writeValueAsString(body));
    for (var c : cookies) if (c != null) req.cookie(c);
    return http.perform(req);
  }

  ResultActions call(String method, String path, Object body, Cookie... cookies) throws Exception {
    var req = request(org.springframework.http.HttpMethod.valueOf(method), path).with(csrf())
        .contentType("application/json").content(body == null ? "{}" : json.writeValueAsString(body));
    for (var c : cookies) if (c != null) req.cookie(c);
    return http.perform(req);
  }

  JsonNode body(ResultActions r) throws Exception {
    return json.readTree(r.andReturn().getResponse().getContentAsString());
  }

  Cookie[] login(String name) throws Exception {
    return post("/api/v1/auth/login", Map.of("username", name, "password", PW)).andExpect(status().isOk())
        .andReturn().getResponse().getCookies();
  }

  static Cookie access(Cookie[] all) {
    return Arrays.stream(all).filter(c -> c.getName().equals(Tokens.ACCESS) && !c.getValue().isEmpty()).findFirst().orElse(null);
  }

  String lastCode() {
    synchronized (sent) {
      for (int i = sent.size() - 1; i >= 0; i--)
        if (sent.get(i).get("reply_markup") instanceof Map<?, ?> m && m.get("inline_keyboard") instanceof List<?> rows
            && !rows.isEmpty() && ((List<?>) rows.getFirst()).getFirst() instanceof Map<?, ?> b && b.get("copy_text") instanceof Map<?, ?> c)
          return String.valueOf(c.get("text"));
    }
    return null;
  }

  /** Full administrator sign-in: password, then the Telegram code. */
  Cookie adminSession() throws Exception {
    var first = post("/api/v1/auth/login", Map.of("username", adminName, "password", PW, "remember", true)).andExpect(status().isOk());
    assertTrue(body(first).get("admin_otp_required").asBoolean());
    assertNull(access(first.andReturn().getResponse().getCookies()), "no session before the code");
    var pre = first.andReturn().getResponse().getCookie("FINORA_ADMIN_PRE");
    var done = post("/api/v1/auth/admin/verify", Map.of("code", lastCode()), pre).andExpect(status().isOk());
    var cookies = done.andReturn().getResponse().getCookies();
    var refresh = Arrays.stream(cookies).filter(c -> c.getName().equals(Tokens.REFRESH)).findFirst().orElseThrow();
    assertEquals(-1, refresh.getMaxAge(), "administrators are never remembered");
    return access(cookies);
  }

  void stepUp(Cookie admin) throws Exception {
    post("/api/v1/admin/step-up/send", Map.of(), admin).andExpect(status().isOk());
    post("/api/v1/admin/step-up/verify", Map.of("code", lastCode()), admin).andExpect(status().isOk());
  }

  // ------------------------------------------------------------------ tests

  @Test
  @Order(1)
  void rolesMenusAndSingleAdministrator() throws Exception {
    UUID u = user("normal", false);
    assertEquals(1, ((Number) db.row("select role_id from user_roles where user_id=:u", "u", u).get("role_id")).intValue(),
        "every new account is a USER");
    var me = body(http.perform(get("/api/v1/auth/me").cookie(access(login(username(u))))).andExpect(status().isOk()));
    assertEquals("USER", me.get("role").asText());
    assertEquals("/dashboard", me.get("default_route").asText());
    var codes = new ArrayList<String>();
    me.get("menus").forEach(m -> codes.add(m.get("code").asText()));
    assertEquals(List.of("DASHBOARD", "TRANSACTIONS", "WALLETS", "BUDGETS", "SAVINGS", "RECURRING", "CALENDAR", "ANALYTICS", "SETTINGS", "FINANCIAL_HEALTH"), codes);
    assertFalse(me.toString().contains("ADMIN_DASHBOARD"));
    assertFalse(me.toString().contains("password_hash"));

    // Provisioning: refused without Telegram, then succeeds; a second administrator is impossible.
    UUID noTelegram = user("adm_notg", false);
    assertTrue(provisioning.provision(noTelegram).contains("Telegram"));
    UUID withMoney = user("adm_money", true);
    UUID w = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'Cash','CASH','USD') returning id", "u", withMoney);
    assertTrue(provisioning.provision(withMoney).contains("financial records"));
    admin = user("admin_", true);
    adminName = username(admin);
    assertEquals("account promoted to ADMIN", provisioning.provision(admin));
    assertTrue(provisioning.provision(noTelegram).contains("another administrator"));
    // Database-level rule, also for a direct concurrent attempt.
    assertThrows(Exception.class, () -> db.run("update user_roles set role_id=2 where user_id=:u", "u", u));
    assertNotNull(w);
  }

  @Test
  @Order(2)
  void administratorSignInNeedsTheTelegramCode() throws Exception {
    // Wrong code: still no session.
    var first = post("/api/v1/auth/login", Map.of("username", adminName, "password", PW)).andExpect(status().isOk());
    var pre = first.andReturn().getResponse().getCookie("FINORA_ADMIN_PRE");
    String good = lastCode();
    post("/api/v1/auth/admin/verify", Map.of("code", good.equals("000000") ? "111111" : "000000"), pre).andExpect(status().isUnprocessableEntity());
    var cookie = adminSession();
    var me = body(http.perform(get("/api/v1/auth/me").cookie(cookie)).andExpect(status().isOk()));
    assertEquals("ADMIN", me.get("role").asText());
    assertEquals("/admin/dashboard", me.get("default_route").asText());
    assertTrue(me.toString().contains("USER_MANAGEMENT") && !me.toString().contains("\"WALLETS\""));
    assertFalse(me.get("permissions").toString().contains("TRANSACTION_CREATE_OWN"), "no financial write permission");
    http.perform(get("/api/v1/admin/dashboard").cookie(cookie)).andExpect(status().isOk());
    // Normal users and anonymous callers are kept out.
    UUID u = user("plain", false);
    http.perform(get("/api/v1/admin/users").cookie(access(login(username(u))))).andExpect(status().isForbidden());
    http.perform(get("/api/v1/admin/users")).andExpect(status().isUnauthorized());
    assertFalse(db.rows("select 1 from admin_audit_logs where action='ADMIN_LOGIN_SUCCESS' and actor_user_id=:a", "a", admin).isEmpty());
    assertFalse(db.rows("select 1 from admin_audit_logs where action='ADMIN_LOGIN_FAILED' and actor_user_id=:a", "a", admin).isEmpty());
  }

  @Test
  @Order(3)
  void administratorCannotChangeFinancialRecords() throws Exception {
    var cookie = adminSession();
    UUID victim = user("victim", true);
    UUID w = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'Cash','CASH','USD') returning id", "u", victim);
    ledger.post(victim, new Ledger.Entry("INCOME", "Salary", new BigDecimal("100"), w, null, cat(victim, "INCOME"), LocalDate.now(), null, null, null, List.of(), null), UUID.randomUUID());
    UUID t = (UUID) db.row("select id from transactions where user_id=:u", "u", victim).get("id");
    int before = db.rows("select id from transactions where user_id=:u", "u", victim).size();
    // Direct HTTP attempts on personal-finance APIs: all refused.
    call("POST", "/api/v1/wallets", Map.of("name", "X", "type", "CASH", "currency", "USD"), cookie).andExpect(status().isForbidden());
    call("POST", "/api/v1/transactions", Map.of("type", "EXPENSE", "title", "x", "amount", "1", "wallet_id", w.toString()), cookie).andExpect(status().isForbidden());
    call("PUT", "/api/v1/transactions/" + t, Map.of("title", "changed"), cookie).andExpect(status().isForbidden());
    call("DELETE", "/api/v1/transactions/" + t, null, cookie).andExpect(status().isForbidden());
    call("DELETE", "/api/v1/wallets/" + w, null, cookie).andExpect(status().isForbidden());
    call("POST", "/api/v1/budgets", Map.of(), cookie).andExpect(status().isForbidden());
    call("POST", "/api/v1/saving-goals", Map.of(), cookie).andExpect(status().isForbidden());
    http.perform(get("/api/v1/transactions").cookie(cookie)).andExpect(status().isForbidden());
    // There is no admin endpoint that writes money, and no impersonation or password-setting endpoint.
    call("PUT", "/api/v1/admin/users/" + victim + "/password", Map.of("password", "x"), cookie).andExpect(status().is4xxClientError());
    // Service boundary: even a direct call under an administrator identity is refused.
    var ctx = SecurityContextHolder.createEmptyContext();
    var p = new FinoraPrincipal(admin, adminName, false, UUID.randomUUID(), "ADMIN", Set.of());
    ctx.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(p, null, p.authorities()));
    SecurityContextHolder.setContext(ctx);
    try {
      assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> ledger.delete(victim, t));
    } finally {
      SecurityContextHolder.clearContext();
    }
    assertEquals(before, db.rows("select id from transactions where user_id=:u", "u", victim).size());
  }

  @Test
  @Order(4)
  void userManagementStatusDeletionAndAudit() throws Exception {
    var cookie = adminSession();
    UUID u = user("managed", true);
    UUID w = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'Cash','CASH','USD') returning id", "u", u);
    ledger.post(u, new Ledger.Entry("INCOME", "Pay", new BigDecimal("50"), w, null, cat(u, "INCOME"), LocalDate.now(), null, null, null, List.of(), null), UUID.randomUUID());
    var userCookie = access(login(username(u)));

    // List: search, filter, page size cap; the administrator is not listed.
    var list = body(http.perform(get("/api/v1/admin/users").param("q", "managed").param("size", "500").cookie(cookie)).andExpect(status().isOk()));
    assertEquals(100, list.get("size").asInt());
    assertTrue(list.get("content").toString().contains(username(u)));
    assertFalse(body(http.perform(get("/api/v1/admin/users").param("size", "100").cookie(cookie))).toString().contains(adminName));
    http.perform(get("/api/v1/admin/users/" + admin).cookie(cookie)).andExpect(status().isNotFound());
    http.perform(get("/api/v1/admin/users").param("sort", "password_hash").cookie(cookie)).andExpect(status().isOk());

    // Edit: allow-listed fields only; prohibited fields are ignored; optimistic locking.
    var d = body(http.perform(get("/api/v1/admin/users/" + u).cookie(cookie)).andExpect(status().isOk()));
    assertFalse(d.toString().contains("password_hash") || d.toString().contains("otp"));
    int version = d.get("overview").get("version").asInt();
    var edit = new HashMap<String, Object>(Map.of("full_name", "Renamed Person", "version", version, "role", "ADMIN", "password", "hacked-password-1"));
    call("PATCH", "/api/v1/admin/users/" + u, edit, cookie).andExpect(status().isOk());
    assertEquals("Renamed Person", db.row("select full_name from users where id=:u", "u", u).get("full_name"));
    assertEquals(1, ((Number) db.row("select role_id from user_roles where user_id=:u", "u", u).get("role_id")).intValue());
    call("PATCH", "/api/v1/admin/users/" + u, Map.of("full_name", "Stale Edit", "version", version), cookie).andExpect(status().isConflict());
    // Username change needs a recent Telegram code; duplicates are refused.
    db.run("update auth_sessions set step_up_at=now()-interval '1 hour' where user_id=:a", "a", admin);
    int v2 = body(http.perform(get("/api/v1/admin/users/" + u).cookie(cookie))).get("overview").get("version").asInt();
    var stepped = call("PATCH", "/api/v1/admin/users/" + u, Map.of("username", "fresh_name_" + seq.incrementAndGet(), "reason", "user asked", "version", v2), cookie);
    stepped.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("STEP_UP_REQUIRED"));
    stepUp(cookie);
    call("PATCH", "/api/v1/admin/users/" + u, Map.of("username", adminName, "reason", "user asked", "version", v2), cookie).andExpect(status().isConflict());

    // Suspend: sessions end, sign-in and Telegram finance are blocked, data stays.
    call("PATCH", "/api/v1/admin/users/" + u + "/status", Map.of("status", "SUSPENDED"), cookie).andExpect(status().isBadRequest());
    call("PATCH", "/api/v1/admin/users/" + u + "/status", Map.of("status", "SUSPENDED", "reason", "Fraud check"), cookie).andExpect(status().isOk());
    http.perform(get("/api/v1/wallets").cookie(userCookie)).andExpect(status().isUnauthorized());
    post("/api/v1/auth/login", Map.of("username", username(u), "password", PW)).andExpect(status().isForbidden())
        .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("suspended")));
    call("PATCH", "/api/v1/admin/users/" + u + "/status", Map.of("status", "ACTIVE", "reason", "Cleared"), cookie).andExpect(status().isOk());
    login(username(u));

    // Logical deletion keeps every financial record; restore brings the account back.
    int tx = db.rows("select id from transactions where user_id=:u", "u", u).size();
    call("DELETE", "/api/v1/admin/users/" + u, Map.of("reason", "User request", "confirm_username", "wrong"), cookie).andExpect(status().isBadRequest());
    call("DELETE", "/api/v1/admin/users/" + u, Map.of("reason", "User request", "confirm_username", username(u)), cookie).andExpect(status().isOk());
    assertEquals("DELETED", db.row("select status from users where id=:u", "u", u).get("status"));
    assertEquals(tx, db.rows("select id from transactions where user_id=:u", "u", u).size());
    assertEquals(1, db.rows("select id from wallets where user_id=:u", "u", u).size());
    post("/api/v1/auth/login", Map.of("username", username(u), "password", PW)).andExpect(status().isUnauthorized());
    post("/api/v1/admin/users/" + u + "/restore", Map.of("reason", "Mistake"), cookie).andExpect(status().isOk());
    login(username(u));

    var actions = db.rows("select action from admin_audit_logs where target_user_id=:u", "u", u).stream().map(r -> r.get("action")).toList();
    assertTrue(actions.containsAll(List.of("USER_PROFILE_VIEWED", "USER_PROFILE_UPDATED", "USER_SUSPENDED", "USER_ACTIVATED", "USER_SOFT_DELETED", "USER_RESTORED")), actions.toString());
    // The audit trail is append-only.
    assertThrows(Exception.class, () -> db.run("delete from admin_audit_logs where target_user_id=:u", "u", u));
    assertThrows(Exception.class, () -> db.run("update admin_audit_logs set reason='x' where target_user_id=:u", "u", u));
  }

  @Test
  @Order(5)
  void passwordResetRequestAndSessionRevocation() throws Exception {
    var cookie = adminSession();
    UUID u = user("reset", true);
    var userCookie = access(login(username(u)));
    stepUp(cookie);
    int before = sent.size();
    var r = body(post("/api/v1/admin/users/" + u + "/reset-password", Map.of("reason", "Locked out"), cookie).andExpect(status().isOk()));
    assertEquals("NOTIFICATION_SENT", r.get("status").asText());
    assertFalse(r.toString().matches(".*\\b\\d{6}\\b.*"), "no code in the admin response");
    var notice = sent.subList(before, sent.size()).toString();
    assertTrue(notice.contains("Forgot password"), notice);
    assertFalse(notice.contains("copy_text"), "the notice carries no code");
    // The current password still works until the user resets it themself.
    login(username(u));
    var status = body(http.perform(get("/api/v1/admin/users/" + u + "/password-reset-status").cookie(cookie)));
    assertEquals("NOTIFICATION_SENT", status.get("status").asText());

    // Sessions: opaque references only; revoke all signs the user out.
    var sessions = body(http.perform(get("/api/v1/admin/users/" + u + "/sessions").cookie(cookie)).andExpect(status().isOk()));
    assertTrue(sessions.size() > 0);
    assertFalse(sessions.toString().contains(db.row("select id from auth_sessions where user_id=:u limit 1", "u", u).get("id").toString()));
    var fresh = access(login(username(u)));
    post("/api/v1/admin/users/" + u + "/revoke-sessions", Map.of("reason", "Lost phone"), cookie).andExpect(status().isOk());
    http.perform(get("/api/v1/wallets").cookie(fresh)).andExpect(status().isUnauthorized());
    assertNotNull(userCookie);
  }

  @Test
  @Order(6)
  void analyticsSeparateCurrenciesExcludeTransfersAndRank() throws Exception {
    var cookie = adminSession();
    UUID a = user("rich", false), b = user("modest", false), gone = user("gone", false);
    UUID aUsd = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'A','CASH','USD') returning id", "u", a);
    UUID aUsd2 = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'A2','CASH','USD') returning id", "u", a);
    UUID aKhr = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'AK','CASH','KHR') returning id", "u", a);
    UUID bUsd = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'B','CASH','USD') returning id", "u", b);
    UUID gUsd = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'G','CASH','USD') returning id", "u", gone);
    LocalDate d = LocalDate.now(java.time.ZoneId.of("Asia/Phnom_Penh"));
    ledger.post(a, new Ledger.Entry("INCOME", "Pay", new BigDecimal("1000"), aUsd, null, cat(a, "INCOME"), d, null, null, null, List.of(), null), UUID.randomUUID());
    ledger.post(a, new Ledger.Entry("EXPENSE", "Rent", new BigDecimal("300"), aUsd, null, (UUID) db.row("select id from categories where user_id=:u and type='EXPENSE' limit 1", "u", a).get("id"), d, null, null, null, List.of(), null), UUID.randomUUID());
    ledger.post(a, new Ledger.Entry("TRANSFER", "Move", new BigDecimal("200"), aUsd, aUsd2, null, d, null, null, null, List.of(), null), UUID.randomUUID());
    ledger.post(a, new Ledger.Entry("INCOME", "Riel", new BigDecimal("400000"), aKhr, null, cat(a, "INCOME"), d, null, null, null, List.of(), null), UUID.randomUUID());
    ledger.post(b, new Ledger.Entry("INCOME", "Pay", new BigDecimal("200"), bUsd, null, cat(b, "INCOME"), d, null, null, null, List.of(), null), UUID.randomUUID());
    ledger.post(gone, new Ledger.Entry("INCOME", "Pay", new BigDecimal("999999"), gUsd, null, cat(gone, "INCOME"), d, null, null, null, List.of(), null), UUID.randomUUID());
    db.run("update users set status='DELETED' where id=:u", "u", gone);

    var ranking = body(http.perform(get("/api/v1/admin/analytics/rankings").param("metric", "income").param("currency", "USD").param("limit", "50")
        .param("from", d.toString()).param("to", d.toString()).cookie(cookie)).andExpect(status().isOk()));
    var items = ranking.get("items");
    var names = new ArrayList<String>();
    items.forEach(i -> names.add(i.get("username").asText()));
    assertTrue(names.indexOf(username(a)) < names.indexOf(username(b)), names.toString());
    assertFalse(names.contains(username(gone)), "deleted accounts are excluded by default");
    assertEquals("Highest recorded income", ranking.get("label").asText());
    // Per-user summary: USD and KHR are separate; the transfer is neither income nor expense.
    var s = body(http.perform(get("/api/v1/admin/users/" + a + "/financial-summary").cookie(cookie)).andExpect(status().isOk()));
    assertTrue(s.get("read_only").asBoolean());
    JsonNode usd = null, khr = null;
    for (var c : s.get("currencies")) if (c.get("currency").asText().equals("USD")) usd = c; else khr = c;
    assertEquals(0, new BigDecimal("1000").compareTo(new BigDecimal(usd.get("income").asText())));
    assertEquals(0, new BigDecimal("300").compareTo(new BigDecimal(usd.get("expenses").asText())));
    assertEquals(0, new BigDecimal("700").compareTo(new BigDecimal(usd.get("balance").asText())), "transfer moves money between own wallets");
    assertEquals(0, new BigDecimal("400000").compareTo(new BigDecimal(khr.get("income").asText())));
    assertFalse(s.toString().contains("Rent"), "no transaction titles");
    assertFalse(db.rows("select 1 from admin_audit_logs where action='USER_FINANCIAL_SUMMARY_VIEWED' and target_user_id=:u", "u", a).isEmpty());
    assertFalse(db.rows("select 1 from admin_audit_logs where action='FINANCIAL_RANKINGS_VIEWED'").isEmpty());
    // Platform overview: currencies never mixed.
    var overview = body(http.perform(get("/api/v1/admin/analytics/overview").param("from", d.toString()).param("to", d.toString()).cookie(cookie)).andExpect(status().isOk()));
    assertEquals(2, overview.get("data").get("currencies").size());
    http.perform(get("/api/v1/admin/dashboard").cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.data.users.total").exists());
    http.perform(get("/api/v1/admin/system/health").cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.database").value("UP"));
    http.perform(get("/api/v1/admin/telegram/statistics").cookie(cookie)).andExpect(status().isOk());
    var logs = body(http.perform(get("/api/v1/admin/audit-logs").param("action", "USER_FINANCIAL_SUMMARY_VIEWED").cookie(cookie)).andExpect(status().isOk()));
    assertTrue(logs.get("total_elements").asInt() >= 1);
  }

  @Test
  @Order(7)
  void telegramFinanceIsRefusedForTheAdministrator() throws Exception {
    long tg = ((Number) db.row("select telegram_user_id from telegram_accounts where user_id=:a", "a", admin).get("telegram_user_id")).longValue();
    var update = Map.of("update_id", seq.incrementAndGet(), "message", Map.of("message_id", 1, "date", 0, "text", "Lunch $3",
        "from", Map.of("id", tg, "is_bot", false, "first_name", "A"), "chat", Map.of("id", tg, "type", "private")));
    http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/integrations/telegram/webhook")
            .header("X-Telegram-Bot-Api-Secret-Token", "test-webhook-secret-123").contentType("application/json").content(json.writeValueAsString(update)))
        .andExpect(status().isOk());
    for (int i = 0; i < 200 && db.rows("select 1 from telegram_updates where processing_status in ('DONE','FAILED','IGNORED') and telegram_user_id=:t", "t", tg).isEmpty(); i++)
      Thread.sleep(25);
    assertTrue(db.rows("select 1 from telegram_pending_actions where user_id=:a", "a", admin).isEmpty(), "no draft for the administrator");
    for (int i = 0; i < 200 && sent.stream().noneMatch(m -> String.valueOf(m.get("text")).contains("money features")); i++) Thread.sleep(25);
    assertTrue(sent.stream().anyMatch(m -> String.valueOf(m.get("text")).contains("money features")), sent.toString());
  }

  @Test
  @Order(8)
  void everyAdministratorReadEndpointAnswers() throws Exception {
    var cookie = adminSession();
    UUID u = user("reader", true);
    for (String path : List.of(
        "/api/v1/admin/dashboard", "/api/v1/admin/dashboard/user-growth", "/api/v1/admin/dashboard/financial-trends?group=month",
        "/api/v1/admin/dashboard/recent-activity", "/api/v1/admin/users/statistics", "/api/v1/admin/users?status=ACTIVE&telegram=connected&sort=last_login&dir=asc&registered_from=2020-01-01",
        "/api/v1/admin/users/" + u, "/api/v1/admin/users/" + u + "/activity", "/api/v1/admin/users/" + u + "/sessions",
        "/api/v1/admin/users/" + u + "/financial-trends?currency=KHR", "/api/v1/admin/analytics/income-expenses?group=week",
        "/api/v1/admin/analytics/currencies", "/api/v1/admin/analytics/categories?currency=USD", "/api/v1/admin/analytics/user-growth",
        "/api/v1/admin/analytics/feature-adoption", "/api/v1/admin/analytics/rankings?metric=balance&currency=KHR&limit=5",
        "/api/v1/admin/analytics/rankings?metric=transactions", "/api/v1/admin/analytics/rankings?metric=savings",
        "/api/v1/admin/analytics/rankings?metric=net", "/api/v1/admin/analytics/rankings?metric=expenses",
        "/api/v1/admin/audit-logs?q=USER&result=SUCCESS&from=2020-01-01&to=2030-01-01", "/api/v1/admin/telegram/health",
        "/api/v1/admin/telegram/delivery-history", "/api/v1/admin/system/information", "/api/v1/admin/system/jobs"))
      http.perform(get(path).cookie(cookie)).andExpect(status().isOk());
    String auditId = db.row("select id from admin_audit_logs order by created_at desc limit 1").get("id").toString();
    var entry = body(http.perform(get("/api/v1/admin/audit-logs/" + auditId).cookie(cookie)).andExpect(status().isOk()));
    assertTrue(entry.has("action"));
    http.perform(get("/api/v1/admin/analytics/rankings?metric=wealth").cookie(cookie)).andExpect(status().isBadRequest());
    http.perform(get("/api/v1/admin/analytics/overview?currency=EUR").cookie(cookie)).andExpect(status().isOk());
    http.perform(get("/api/v1/admin/analytics/categories?currency=EUR").cookie(cookie)).andExpect(status().isBadRequest());
    var info = body(http.perform(get("/api/v1/admin/system/information").cookie(cookie)));
    assertFalse(info.toString().toLowerCase().contains("password") || info.toString().contains("jdbc"));
  }

  @Test
  @Order(9)
  void sharedTelegramChatDeliversAdministratorCodes() throws Exception {
    // A personal account keeps its Telegram link; the administrator only receives codes in that chat.
    UUID personal = user("owner_personal", true);
    long chat = ((Number) db.row("select telegram_chat_id from telegram_accounts where user_id=:u", "u", personal).get("telegram_chat_id")).longValue();
    db.run("update user_roles set role_id=1 where role_id=2");
    UUID shared = user("shared_admin", false);
    db.run("update users set admin_telegram_chat_id=:c where id=:u", "c", chat, "u", shared);
    assertEquals("account promoted to ADMIN", provisioning.provision(shared));
    admin = shared;
    adminName = username(shared);
    int before = sent.size();
    var cookie = adminSession();
    List<Map<String, Object>> after;
    synchronized (sent) {
      after = new ArrayList<>(sent.subList(before, sent.size()));
    }
    assertTrue(after.stream().anyMatch(m -> String.valueOf(m.get("chat_id")).equals(String.valueOf(chat))));
    http.perform(get("/api/v1/admin/dashboard").cookie(cookie)).andExpect(status().isOk());
    // The personal account still owns the Telegram identity and its finance features.
    assertEquals(personal, db.row("select user_id from telegram_accounts where telegram_chat_id=:c", "c", chat).get("user_id"));
  }

  @Test
  @Order(10)
  void administratorSeesUserTelegramPhotos() throws Exception {
    var cookie = adminSession();
    UUID u = user("pictured", true);
    byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0};
    db.run("insert into user_avatars(user_id,content,content_type,telegram_file_unique_id) values(:u,:c,'image/png','p1')", "u", u, "c", png);
    db.run("update users set avatar_checked_at=now() where id=:u", "u", u);
    var r = http.perform(get("/api/v1/admin/users/" + u + "/avatar").cookie(cookie)).andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "image/png")).andReturn().getResponse();
    assertArrayEquals(png, r.getContentAsByteArray());
    var detail = body(http.perform(get("/api/v1/admin/users/" + u).cookie(cookie)).andExpect(status().isOk()));
    assertTrue(detail.at("/overview/avatar_version").isNumber(), detail.toString());
    var list = body(http.perform(get("/api/v1/admin/users?q=" + username(u)).cookie(cookie)).andExpect(status().isOk()));
    assertTrue(list.at("/content/0/avatar_version").isNumber(), list.toString());
    var recent = body(http.perform(get("/api/v1/admin/dashboard/recent-activity").cookie(cookie)).andExpect(status().isOk()));
    assertTrue(recent.toString().contains("avatar_version"));
    // The administrator account itself is not a user target; unknown ids are 404.
    http.perform(get("/api/v1/admin/users/" + admin + "/avatar").cookie(cookie)).andExpect(status().isNotFound());
    // The user sees their own photo; a user without one gets 404.
    var own = access(login(username(u)));
    http.perform(get("/api/v1/account/avatar").cookie(own)).andExpect(status().isOk());
    http.perform(get("/api/v1/admin/users/" + u + "/avatar").cookie(own)).andExpect(status().isForbidden());
    var plain = access(login(username(user("plain", false))));
    http.perform(get("/api/v1/account/avatar").cookie(plain)).andExpect(status().isNotFound());
  }

  @Test
  @Order(11)
  void languageBelongsToTheSignedInAccount() throws Exception {
    var own = access(login(username(user("localekm", true))));
    var other = access(login(username(user("localeen", true))));
    call("PATCH", "/api/v1/account/language", Map.of("language", "km"), own).andExpect(status().isOk());
    call("PATCH", "/api/v1/account/language", Map.of("language", "invalid"), own)
        .andExpect(status().isUnprocessableEntity());
    assertEquals("km", body(http.perform(get("/api/v1/preferences").cookie(own))).path("language").asText());
    assertEquals("en", body(http.perform(get("/api/v1/preferences").cookie(other))).path("language").asText());
    var admin = adminSession();
    call("PATCH", "/api/v1/account/language", Map.of("language", "km"), admin).andExpect(status().isOk());
    call("PATCH", "/api/v1/account/language", Map.of("language", "en"), admin).andExpect(status().isOk());
  }

  @Test
  @Order(11)
  void appearanceIsPerAccountValidatedAndNeverFinancial() throws Exception {
    UUID u = user("styled", true), other = user("plainstyle", true);
    var own = access(login(username(u)));
    var theirs = access(login(username(other)));
    long txBefore = ((Number) db.row("select count(*) c from transactions").get("c")).longValue();
    var d = body(http.perform(get("/api/v1/account/appearance").cookie(own)).andExpect(status().isOk()));
    assertEquals("GLACIER", d.get("theme").asText());
    assertEquals("GLACIER_FLOW", d.at("/backgrounds/GLACIER").asText());
    assertEquals("BALANCED", d.get("glass_intensity").asText());
    // Wallpapers are remembered per theme; light/dark lives in the legacy preference too.
    var changed = body(call("PATCH", "/api/v1/account/appearance", Map.of(
        "theme", "RETRO_ARCADE", "appearance_mode", "DARK", "backgrounds", Map.of("RETRO_ARCADE", "BLUE_SKY", "GLACIER", "OCEAN_MIST"),
        "illustration_mode", "MINIMAL", "motion_preference", "REDUCED", "interface_density", "COMPACT", "hide_balances_by_default", true), own)
        .andExpect(status().isOk()));
    assertEquals("RETRO_ARCADE", changed.get("theme").asText());
    assertEquals("BLUE_SKY", changed.at("/backgrounds/RETRO_ARCADE").asText());
    assertEquals("OCEAN_MIST", changed.at("/backgrounds/GLACIER").asText());
    assertTrue(changed.get("version").asLong() >= 1);
    var prefs = db.row("select theme,dashboard_layout,privacy,reduced_motion from user_preferences where user_id=:u", "u", u);
    assertEquals("dark", prefs.get("theme"));
    assertEquals("compact", prefs.get("dashboard_layout"));
    assertEquals(true, prefs.get("privacy"));
    assertEquals(true, prefs.get("reduced_motion"));
    var me = body(http.perform(get("/api/v1/auth/me").cookie(own)).andExpect(status().isOk()));
    assertEquals("RETRO_ARCADE", me.at("/appearance/theme").asText());
    assertEquals("DARK", me.at("/appearance/appearance_mode").asText());
    // Another account is unaffected.
    var them = body(http.perform(get("/api/v1/account/appearance").cookie(theirs)).andExpect(status().isOk()));
    assertEquals("GLACIER", them.get("theme").asText());
    // Only known keys and values are accepted.
    call("PATCH", "/api/v1/account/appearance", Map.of("theme", "NEON"), own).andExpect(status().isUnprocessableEntity());
    call("PATCH", "/api/v1/account/appearance", Map.of("theme=1,user_id", "GLACIER"), own).andExpect(status().isUnprocessableEntity());
    call("PATCH", "/api/v1/account/appearance", Map.of("backgrounds", Map.of("GLACIER", "BLUE_SKY")), own).andExpect(status().isUnprocessableEntity());
    call("PATCH", "/api/v1/account/appearance", Map.of("sidebar_collapsed", "yes"), own).andExpect(status().isUnprocessableEntity());
    // Reset restores appearance defaults only.
    var reset = body(post("/api/v1/account/appearance/reset", Map.of(), own).andExpect(status().isOk()));
    assertEquals("GLACIER", reset.get("theme").asText());
    assertEquals("SYSTEM", reset.get("appearance_mode").asText());
    assertFalse(reset.get("hide_balances_by_default").asBoolean());
    // The administrator can personalise the console too (no financial lock involved).
    var admin = adminSession();
    call("PATCH", "/api/v1/account/appearance", Map.of("theme", "RETRO_ARCADE", "appearance_mode", "LIGHT"), admin).andExpect(status().isOk());
    assertEquals("RETRO_ARCADE", body(http.perform(get("/api/v1/auth/me").cookie(admin))).at("/appearance/theme").asText());
    // Signed-out requests are refused.
    http.perform(get("/api/v1/account/appearance")).andExpect(status().isUnauthorized());
    assertEquals(txBefore, ((Number) db.row("select count(*) c from transactions").get("c")).longValue());
  }

  @Test
  @Order(12)
  void globalCategoriesReachEveryAccountWithoutTouchingFinance() throws Exception {
    UUID a = user("globala", true), b = user("globalb", true);
    var own = access(login(username(a)));
    var other = access(login(username(b)));
    var admin = adminSession();
    long txBefore = ((Number) db.row("select count(*) c from transactions").get("c")).longValue();
    String name = "Tuk-tuk " + seq.incrementAndGet();

    // Only the administrator can manage global categories.
    call("POST", "/api/v1/admin/categories", Map.of("name", name, "type", "EXPENSE"), own).andExpect(status().isForbidden());
    http.perform(get("/api/v1/admin/categories")).andExpect(status().isUnauthorized());
    call("POST", "/api/v1/admin/categories", Map.of("name", " ", "type", "EXPENSE"), admin).andExpect(status().isUnprocessableEntity());
    call("POST", "/api/v1/admin/categories", Map.of("name", name, "type", "LOAN"), admin).andExpect(status().isUnprocessableEntity());
    call("POST", "/api/v1/admin/categories", Map.of("name", name, "type", "EXPENSE", "color", "red"), admin).andExpect(status().isUnprocessableEntity());

    var created = body(call("POST", "/api/v1/admin/categories", Map.of("name", name, "type", "EXPENSE", "color", "#34BCA2", "icon", "Car"), admin)
        .andExpect(status().isCreated()));
    String gid = created.get("id").asText();
    assertTrue(created.get("accounts").asLong() >= 2);
    call("POST", "/api/v1/admin/categories", Map.of("name", name.toUpperCase(), "type", "EXPENSE"), admin).andExpect(status().isConflict());

    // Every account sees it in its own category list, owned by that account.
    for (var c : List.of(own, other)) {
      var list = body(http.perform(get("/api/v1/categories").cookie(c)).andExpect(status().isOk()));
      var found = new ArrayList<JsonNode>();
      list.forEach(n -> { if (name.equals(n.get("name").asText())) found.add(n); });
      assertEquals(1, found.size());
      assertTrue(found.get(0).get("is_global").asBoolean());
      assertEquals(gid, found.get(0).get("global_category_id").asText());
    }
    UUID copy = (UUID) db.row("select id from categories where user_id=:u and global_category_id=cast(:g as uuid)", "u", a, "g", gid).get("id");

    // Users can favourite it but not rename or archive it.
    call("PUT", "/api/v1/categories/" + copy, Map.of("name", "Mine now", "type", "EXPENSE", "favorite", true), own).andExpect(status().isOk());
    var mine = db.row("select name,favorite from categories where id=:id", "id", copy);
    assertEquals(name, mine.get("name"));
    assertEquals(true, mine.get("favorite"));
    call("DELETE", "/api/v1/categories/" + copy, null, own).andExpect(status().isForbidden());

    // A user's existing category with the same name is linked, not duplicated.
    String shared = "Pet care " + seq.incrementAndGet();
    db.run("insert into categories(user_id,name,type) values(:u,:n,'EXPENSE')", "u", b, "n", shared);
    body(call("POST", "/api/v1/admin/categories", Map.of("name", shared, "type", "EXPENSE"), admin).andExpect(status().isCreated()));
    assertEquals(1L, ((Number) db.row("select count(*) c from categories where user_id=:u and name=:n", "u", b, "n", shared).get("c")).longValue());

    // Renames reach every copy; stale versions are refused.
    long v = created.get("version").asLong();
    String renamed = name + " ride";
    call("PUT", "/api/v1/admin/categories/" + gid, Map.of("name", renamed, "color", "#34BCA2", "icon", "Car", "version", v), admin).andExpect(status().isOk());
    call("PUT", "/api/v1/admin/categories/" + gid, Map.of("name", "Old", "version", v), admin).andExpect(status().isConflict());
    assertEquals(renamed, db.row("select name from categories where id=:id", "id", copy).get("name"));

    // Archive hides every copy (history kept); restore brings them back.
    call("POST", "/api/v1/admin/categories/" + gid + "/archive", null, admin).andExpect(status().isOk());
    assertEquals(true, db.row("select archived from categories where id=:id", "id", copy).get("archived"));
    call("POST", "/api/v1/admin/categories/" + gid + "/restore", null, admin).andExpect(status().isOk());
    assertEquals(false, db.row("select archived from categories where id=:id", "id", copy).get("archived"));

    // Usage counts: recorded transactions per category (counts only, no amounts).
    UUID wa = db.insert("insert into wallets(user_id,name,type,currency) values(:u,'Cash','CASH','USD') returning id", "u", a);
    ledger.post(a, new Ledger.Entry("INCOME", "Pay", new BigDecimal("50"), wa, null, cat(a, "INCOME"), LocalDate.now(), null, null, null, List.of(), null), UUID.randomUUID());
    ledger.post(a, new Ledger.Entry("EXPENSE", "Ride", new BigDecimal("2"), wa, null, copy, LocalDate.now(), null, null, null, List.of(), null), UUID.randomUUID());
    ledger.post(a, new Ledger.Entry("EXPENSE", "Ride back", new BigDecimal("2"), wa, null, copy, LocalDate.now(), null, null, null, List.of(), null), UUID.randomUUID());
    var listed = body(http.perform(get("/api/v1/admin/categories").cookie(admin)).andExpect(status().isOk()));
    JsonNode mineRow = null, salary = null;
    for (var n : listed) {
      if (gid.equals(n.get("id").asText())) mineRow = n;
      if ("Salary".equals(n.get("name").asText()) && "INCOME".equals(n.get("type").asText())) salary = n;
    }
    assertNotNull(mineRow);
    assertEquals(2, mineRow.get("transactions").asLong());
    assertEquals(1, mineRow.get("users_using").asLong());
    assertFalse(mineRow.get("builtin").asBoolean());
    assertFalse(mineRow.has("amount"));
    // The default categories every account starts with are listed as built-in globals (V15).
    assertNotNull(salary);
    assertTrue(salary.get("builtin").asBoolean());
    assertTrue(salary.get("accounts").asLong() >= 2);
    assertEquals(1L, ((Number) db.row("select count(*) c from categories where user_id=:u and type='INCOME' and name='Salary' and global_category_id is not null", "u", a).get("c")).longValue());

    // A new account gets it at sign-up; the change is audited.
    UUID fresh = user("globalc", false);
    identity.seedDefaults(fresh);
    assertEquals(1L, ((Number) db.row("select count(*) c from categories where user_id=:u and global_category_id=cast(:g as uuid)", "u", fresh, "g", gid).get("c")).longValue());
    assertTrue(((Number) db.row("select count(*) c from admin_audit_logs where action like 'GLOBAL_CATEGORY_%'").get("c")).longValue() >= 4);
    // The admin endpoints wrote no financial rows (the 3 above were posted by the test itself).
    assertEquals(txBefore + 3, ((Number) db.row("select count(*) c from transactions").get("c")).longValue());
  }
}
