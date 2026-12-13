import { test, expect } from "@playwright/test";
import { resolve } from "node:path";
const sizes = [320, 375, 390, 430, 768, 1024, 1440, 1920];
test("login, theme, public demo and responsive shell", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("heading", { name: "Welcome back" })).toBeVisible();
  // Native sign-in only: no Google, no email.
  await expect(page.getByText(/Google/)).toHaveCount(0);
  await expect(page.getByLabel(/email/i)).toHaveCount(0);
  await page.getByRole("button", { name: "dark theme" }).click();
  await expect(page.locator("html")).toHaveAttribute("data-appearance", "dark");
  await page.getByRole("button", { name: "light theme" }).click();
  await page.screenshot({ path: resolve("../docs/login.png") });
  await page.getByRole("link", { name: "Explore demo" }).click();
  await expect(page.getByRole("heading", { name: "Dashboard" })).toBeVisible();
  await page.getByRole("button", { name: "Toggle balance privacy" }).click();
  await expect(page.getByText("$12,540.00")).toHaveCount(0);
  await page.getByRole("button", { name: "Toggle balance privacy" }).click();
  for (const width of sizes) {
    await page.setViewportSize({ width, height: 900 });
    expect(
      await page.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
    ).toBeTruthy();
  }
  await page.setViewportSize({ width: 1440, height: 970 });
  await expect(page.locator(".recharts-pie-sector").first()).toBeVisible();
  await page.waitForFunction(
    () => document.querySelectorAll(".recharts-bar-rectangle").length >= 14,
  );
  await page.waitForTimeout(1500);
  await page.screenshot({
    path: resolve("../docs/dashboard-demo.png"),
    fullPage: true,
  });
  await page.getByRole("link", { name: "Exit demo" }).click();
  await expect(page.getByRole("heading", { name: "Welcome back" })).toBeVisible();
});
test("onboard, record, plan, refresh and navigate on mobile", async ({
  page,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  await page.goto("/__fixture/login");
  for (let i = 0; i < 3; i++)
    await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByLabel("Opening balance").fill("1000");
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByRole("button", { name: "Open dashboard" }).click();
  await expect(
    page.getByRole("heading", { name: "Dashboard", exact: true }),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "$1,000.00", exact: true }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Quick add", exact: true }).click();
  let dialog = page.getByRole("dialog");
  await dialog
    .getByRole("textbox", { name: "Amount", exact: true })
    .fill("25.40");
  await dialog.getByLabel("Category").selectOption({ label: "Food & dining" });
  await dialog.getByLabel("Title", { exact: true }).fill("Lunch");
  await dialog
    .getByRole("button", { name: "Save transaction", exact: true })
    .click();
  await expect(dialog).not.toBeVisible();
  await page.reload();
  await expect(page.getByText("Lunch", { exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Wallets", exact: true }).click();
  await page.getByRole("button", { name: "New wallet" }).click();
  dialog = page.getByRole("dialog");
  await dialog.getByLabel("Wallet name").fill("Savings wallet");
  await dialog.getByRole("button", { name: "Save", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await page
    .getByRole("button", { name: "Transfer", exact: true })
    .first()
    .click();
  dialog = page.getByRole("dialog");
  await dialog
    .getByRole("textbox", { name: "Amount", exact: true })
    .fill("100");
  await dialog
    .getByLabel("Destination wallet")
    .selectOption({ label: "Savings wallet · USD" });
  await dialog
    .getByRole("button", { name: "Save transaction", exact: true })
    .click();
  await expect(dialog).not.toBeVisible();
  await page
    .getByRole("link", { name: "Savings", exact: true })
    .first()
    .click();
  await page.getByRole("button", { name: "New goal" }).click();
  dialog = page.getByRole("dialog");
  await dialog.getByLabel("Goal name").fill("Travel fund");
  await dialog.getByLabel("Target amount").fill("2000");
  await dialog.getByLabel("Target date").fill("2028-12-15");
  await dialog.getByRole("button", { name: "Save", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await page.getByRole("button", { name: "Contribute", exact: true }).click();
  dialog = page.getByRole("dialog");
  await dialog.getByLabel("Amount").fill("50");
  await dialog.getByRole("button", { name: "Save", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await expect(page.getByText("$50.00 of $2,000.00")).toBeVisible();
  await page.getByRole("button", { name: "Simulator", exact: true }).click();
  await page.getByRole("button", { name: "Calculate projection" }).click();
  await expect(page.getByText("Required per period")).toBeVisible();
  await page.getByRole("button", { name: "Close dialog" }).click();
  await page.getByRole("link", { name: "Budgets", exact: true }).click();
  await page.getByRole("button", { name: "New budget" }).click();
  dialog = page.getByRole("dialog");
  await dialog.getByLabel("Budget name").fill("Monthly spending");
  await dialog.getByLabel("Spending limit").fill("400");
  await dialog.getByRole("button", { name: "Save", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await expect(page.getByRole("heading", { name: "$25.40" })).toBeVisible();
  await page.getByRole("link", { name: "Recurring", exact: true }).click();
  await page.getByRole("button", { name: "New rule" }).click();
  dialog = page.getByRole("dialog");
  await dialog.getByLabel("Rule name").fill("Internet bill");
  await dialog
    .getByLabel("Income or expense category")
    .selectOption({ label: "Expense · Internet" });
  await dialog.getByLabel("Amount", { exact: true }).fill("10");
  await dialog.getByRole("button", { name: "Save", exact: true }).click();
  await expect(dialog).not.toBeVisible();
  await page
    .getByRole("button", { name: "Confirm", exact: true })
    .first()
    .click();
  await expect(
    page.getByRole("button", { name: "Confirm", exact: true }).first(),
  ).toBeDisabled();
  await page.getByRole("link", { name: "Transactions", exact: true }).click();
  await expect(
    page.getByRole("heading", { name: "Transactions", exact: true }),
  ).toBeVisible();
  await expect(
    page.locator(".tx-table").getByText("Internet bill", { exact: true }),
  ).toBeVisible();
  const csv = await page.request.get("/api/v1/transactions/export");
  expect(await csv.text()).toContain("Internet bill");
  await page.goto("/dashboard");
  await expect(
    page.getByRole("button", { name: "$964.60", exact: true }),
  ).toBeVisible();
  await expect(page.locator(".recharts-pie-sector").first()).toBeVisible();
  await page.waitForTimeout(1500);
  await page.screenshot({ path: resolve("../docs/dashboard.png") });
  await page
    .getByRole("link", { name: "Dashboard", exact: true })
    .first()
    .click();
  await page
    .getByRole("combobox", { name: "Financial period" })
    .selectOption("Last month");
  await expect(
    page.getByText("No activity in this period").first(),
  ).toBeVisible();
  for (const path of [
    "/transactions",
    "/wallets",
    "/budgets",
    "/savings",
    "/recurring",
    "/calendar",
    "/analytics",
    "/settings",
    "/dashboard",
  ]) {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    for (const width of sizes) {
      await page.setViewportSize({ width, height: 900 });
      await expect
        .poll(
          () =>
            page.evaluate(() =>
              document.documentElement.scrollWidth <= innerWidth
                ? []
                : [...document.querySelectorAll("main *")]
                    .filter(
                      (el) => el.getBoundingClientRect().right > innerWidth + 1,
                    )
                    .map((el) => el.tagName + "." + el.classList.value)
                    .slice(0, 8),
            ),
          { message: path + " at " + width },
        )
        .toEqual([]);
    }
  }
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({
    path: resolve("../docs/mobile.png"),
    fullPage: false,
  });
  await page.getByRole("button", { name: "More", exact: true }).click();
  await page
    .getByRole("dialog")
    .getByRole("link", { name: "Calendar" })
    .click();
  await expect(
    page.getByRole("heading", { name: "Financial calendar" }),
  ).toBeVisible();
  await page.goto("/dashboard");
  await page
    .getByRole("button", { name: "Toggle privacy", exact: true })
    .click();
  await expect(
    page.getByRole("button", { name: "$964.60", exact: true }),
  ).toHaveCount(0);
  await page.getByRole("button", { name: "Toggle theme", exact: true }).click();
  await expect(page.locator("html")).toHaveAttribute("data-appearance", "dark");
  await page.reload();
  await expect(
    page.getByRole("heading", { name: "Dashboard", exact: true }),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "$964.60", exact: true }),
  ).toHaveCount(0);
  await page.evaluate(async () => {
    await navigator.serviceWorker.ready;
  });
  const cached = await page.evaluate(async () => {
    const urls: string[] = [];
    for (const name of await caches.keys()) {
      for (const req of await (await caches.open(name)).keys())
        urls.push(new URL(req.url).pathname);
    }
    return urls;
  });
  expect(
    cached.filter(
      (url) =>
        url.startsWith("/api/") ||
        url.startsWith("/login/") ||
        url.startsWith("/oauth2/"),
    ),
  ).toEqual([]);
  await page.context().setOffline(true);
  await page.goto("/wallets");
  await expect(
    page.getByRole("heading", { name: "You’re offline" }),
  ).toBeVisible();
  await page.context().setOffline(false);
  expect(errors).toEqual([]);
});
test("register through Telegram, verify the code, set a password and onboard", async ({
  page,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  const name = "dara_" + Date.now().toString(36);
  await page.goto("/");
  await page.getByRole("button", { name: "Create an account" }).click();
  const connect = page.getByRole("button", { name: "Connect Telegram" });
  await expect(connect).toBeDisabled();
  await page.getByLabel("Full name").fill("Dara Sok");
  await expect(connect).toBeDisabled();
  await page.getByLabel("Username").fill(name);
  await expect(page.getByText("✓ Available")).toBeVisible();
  await expect(connect).toBeEnabled();
  await page.screenshot({ path: resolve("../docs/register.png") });
  await connect.click();
  const open = page.getByRole("link", { name: "Open Telegram" });
  await expect(open).toBeVisible();
  const link = (await open.getAttribute("href"))!;
  expect(link).toMatch(/^https:\/\/t\.me\/FinoraPeronalFinanceBot\?start=reg_[A-Za-z0-9_-]{43}$/);
  await page.screenshot({ path: resolve("../docs/register-telegram.png") });
  // The fixture plays the Telegram user: open the link as @name and press "Yes, connect".
  // The Telegram username may differ from the Finora username the user chose.
  const params = new URLSearchParams({ link, username: "tg_" + name });
  expect((await page.request.get(`/__fixture/telegram/connect?${params}`)).ok()).toBe(true);
  await expect(page.getByRole("heading", { name: "Enter your code" })).toBeVisible();
  // Switching to Telegram may reload the tab on phones: the sign-up resumes at the same step.
  await page.reload();
  await expect(page.getByRole("heading", { name: "Enter your code" })).toBeVisible();
  await expect(page.getByText(`@tg_${name}`)).toBeVisible();
  const verify = page.getByRole("button", { name: "Verify", exact: true });
  await expect(verify).toBeDisabled();
  const { code } = await (await page.request.get("/__fixture/telegram/code")).json();
  expect(code).toMatch(/^\d{6}$/);
  // Paste the whole code into the first box.
  await page.getByLabel("Digit 1").focus();
  await page.evaluate((c) => {
    const data = new DataTransfer();
    data.setData("text", c);
    document.activeElement!.dispatchEvent(new ClipboardEvent("paste", { clipboardData: data, bubbles: true }));
  }, code);
  await expect(verify).toBeEnabled();
  await page.screenshot({ path: resolve("../docs/register-code.png") });
  await verify.click();
  await expect(page.getByRole("heading", { name: "Create your password" })).toBeVisible();
  const create = page.getByRole("button", { name: "Create account" });
  await page.getByLabel("New password").fill("Short1");
  await page.getByLabel("Confirm password").fill("Short1");
  await expect(create).toBeDisabled(); // under 8 characters
  await page.getByLabel("New password").fill("Kampot pepper and sea salt");
  await page.getByLabel("Confirm password").fill("Kampot pepper and sea salt");
  await expect(create).toBeEnabled();
  await page.screenshot({ path: resolve("../docs/register-password.png") });
  await create.click();
  // Straight into Finora: no recovery-code screen.
  await expect(page.getByRole("heading", { name: /Welcome, Dara/ })).toBeVisible();
  await expect(page.getByText(/recovery code/i)).toHaveCount(0);
  expect((await page.request.get("/api/v1/wallets")).status()).toBe(200);
  // Both tokens are HttpOnly cookies, invisible to page scripts.
  const cookies = await page.context().cookies();
  expect(cookies.find((c) => c.name === "FINORA_ACCESS")?.httpOnly).toBe(true);
  expect(cookies.find((c) => c.name === "FINORA_REFRESH")?.httpOnly).toBe(true);
  expect(await page.evaluate(() => document.cookie)).not.toContain("FINORA_");
  // Access token gone (as if expired): the refresh token silently restores the session.
  await page.context().clearCookies({ name: "FINORA_ACCESS" });
  await page.reload();
  await expect(page.getByRole("heading", { name: /Welcome, Dara/ })).toBeVisible();
  // Signing in from another browser with username + password signs this one out.
  const other = await page.context().browser()!.newContext({ baseURL: "http://127.0.0.1:18080" });
  const second = await other.newPage();
  await second.goto("/");
  await second.getByLabel("Username").fill(name);
  await second.getByLabel("Password", { exact: true }).fill("Kampot pepper and sea salt");
  await second.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(second.getByRole("heading", { name: /Welcome, Dara/ })).toBeVisible();
  await page.reload();
  await expect(page.getByText("You signed in on another device")).toBeVisible();
  await other.close();
  expect(errors).toEqual([]);
});
test("edit overwrites a transaction and delete removes it", async ({
  page,
}) => {
  await page.goto("/__fixture/login");
  for (let i = 0; i < 3; i++)
    await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByLabel("Opening balance").fill("100");
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByRole("button", { name: "Open dashboard" }).click();
  await page.getByRole("button", { name: "Quick add", exact: true }).click();
  let dialog = page.getByRole("dialog");
  await dialog.getByRole("textbox", { name: "Amount", exact: true }).fill("12");
  await dialog.getByLabel("Title", { exact: true }).fill("Wrong coffee");
  await dialog.getByRole("button", { name: "Save transaction" }).click();
  await expect(dialog).not.toBeVisible();
  await page.goto("/transactions");
  await page.getByRole("button", { name: /Wrong coffee/ }).click();
  await page.getByRole("button", { name: "Edit", exact: true }).click();
  dialog = page.getByRole("dialog");
  await dialog.getByRole("textbox", { name: "Amount", exact: true }).fill("4.50");
  await dialog.getByLabel("Title", { exact: true }).fill("Coffee");
  await dialog.getByRole("button", { name: "Save changes" }).click();
  await expect(dialog).not.toBeVisible();
  // One corrected row; no reversed copy left behind.
  await expect(page.getByRole("button", { name: /Coffee/ })).toHaveCount(1);
  await expect(page.getByText("Wrong coffee")).toHaveCount(0);
  await expect(page.getByText(/Reversed/)).toHaveCount(0);
  await expect(page.getByText("−$4.50")).toBeVisible();
  await page.getByRole("button", { name: /Coffee/ }).click();
  page.once("dialog", (d) => d.accept());
  await page.getByRole("button", { name: "Delete" }).click();
  await expect(page.getByRole("button", { name: /Coffee/ })).toHaveCount(0);
  await page.goto("/wallets");
  await expect(page.getByText("$100.00").first()).toBeVisible();
});

test("a change in one tab appears live in another without reloading", async ({
  page,
  context,
}) => {
  await page.goto("/__fixture/login");
  for (let i = 0; i < 3; i++)
    await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByLabel("Opening balance").fill("100");
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByRole("button", { name: "Open dashboard" }).click();
  // Onboarding must be saved before navigating away.
  await expect(page.getByRole("button", { name: "Quick add", exact: true })).toBeVisible();
  // Resolves once the reloaded page's live socket is connected ("ready" frame).
  const live = new Promise<void>((resolve) =>
    page.on("websocket", (ws) =>
      ws.on("framereceived", (f) => {
        if (String(f.payload).includes('"ready"')) resolve();
      }),
    ),
  );
  await page.goto("/transactions");
  await live;
  await expect(page.getByText("Live noodles")).toHaveCount(0);

  const other = await context.newPage();
  await other.goto("/dashboard");
  await other.getByRole("button", { name: "Quick add", exact: true }).click();
  const dialog = other.getByRole("dialog");
  await dialog.getByRole("textbox", { name: "Amount", exact: true }).fill("7");
  await dialog.getByLabel("Title", { exact: true }).fill("Live noodles");
  await dialog.getByRole("button", { name: "Save transaction" }).click();
  await expect(dialog).not.toBeVisible();

  // The first tab was never reloaded or focused: the WebSocket push refreshed it.
  await expect(page.getByRole("button", { name: /Live noodles/ })).toBeVisible({ timeout: 5000 });
});

test("administrator console: Telegram-code sign-in, users, step-up suspension and audit", async ({
  page,
  browser,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  // A normal user never sees the console and can't open admin routes.
  const userContext = await browser.newContext({ baseURL: "http://127.0.0.1:18080" });
  const userPage = await userContext.newPage();
  await userPage.goto("/__fixture/login");
  for (let i = 0; i < 3; i++)
    await userPage.getByRole("button", { name: "Continue", exact: true }).click();
  await userPage.getByLabel("Opening balance").fill("100");
  await userPage.getByRole("button", { name: "Continue", exact: true }).click();
  await userPage.getByRole("button", { name: "Open dashboard" }).click();
  await expect(userPage.getByRole("button", { name: "Quick add", exact: true })).toBeVisible();
  await expect(userPage.getByRole("link", { name: "User Management" })).toHaveCount(0);
  await userPage.goto("/admin/users");
  await expect(userPage).toHaveURL(/\/dashboard$/);
  expect((await userPage.request.get("/api/v1/admin/users")).status()).toBe(403);
  await userContext.close();

  // Administrator: password, then the Telegram code; no session before the code.
  const admin = await (await page.request.get("/__fixture/admin")).json();
  await page.goto("/");
  await page.getByLabel("Username").fill(admin.username);
  await page.getByLabel("Password", { exact: true }).fill(admin.password);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Administrator verification" })).toBeVisible();
  expect((await page.request.get("/api/v1/admin/dashboard")).status()).toBe(401);
  const { code } = await (await page.request.get("/__fixture/telegram/code")).json();
  await page.getByLabel("Digit 1").focus();
  await page.evaluate((c) => {
    const data = new DataTransfer();
    data.setData("text", c);
    document.activeElement!.dispatchEvent(new ClipboardEvent("paste", { clipboardData: data, bubbles: true }));
  }, code);
  await page.getByRole("button", { name: "Verify and continue" }).click();
  await expect(page.getByRole("heading", { name: "Platform overview" })).toBeVisible();
  await expect(page.getByText("Admin Console").first()).toBeVisible();
  await expect(page.getByRole("button", { name: "Quick add", exact: true })).toHaveCount(0);
  await expect(page.getByText("Registered users")).toBeVisible();
  await page.waitForTimeout(800);
  await page.screenshot({ path: resolve("../docs/admin-dashboard.png"), fullPage: true });
  // Personal-finance routes lead back to the console; finance APIs are refused.
  expect((await page.request.get("/api/v1/wallets")).status()).toBe(403);

  // User Management: suspend a user through the confirmation dialog and the step-up code.
  await page.getByRole("link", { name: "User Management" }).click();
  await expect(page.getByRole("heading", { name: "User Management" })).toBeVisible();
  const row = page.locator(".admin-table tbody tr").filter({ hasText: "Active" }).first();
  await expect(row).toBeVisible();
  const username = (await row.locator("td").nth(1).textContent())!.trim();
  await page.screenshot({ path: resolve("../docs/admin-users.png"), fullPage: true });
  await row.getByRole("button", { name: /Actions for/ }).click();
  await page.getByRole("menuitem", { name: "Suspend" }).click();
  await page.getByLabel("Reason (required)").fill("Suspicious activity review");
  await page.getByRole("button", { name: "Confirm suspension" }).click();
  // Signing in with the Telegram code counts as a fresh verification for 5 minutes; after that the
  // console asks for a new code (covered in AdminIT). Answer it if it appears.
  const prompt = page.getByRole("heading", { name: "Confirm it's you" });
  if (await prompt.isVisible({ timeout: 1500 }).catch(() => false)) {
    const step = await (await page.request.get("/__fixture/telegram/code")).json();
    await page.getByLabel("Digit 1").focus();
    await page.evaluate((c) => {
      const data = new DataTransfer();
      data.setData("text", c);
      document.activeElement!.dispatchEvent(new ClipboardEvent("paste", { clipboardData: data, bubbles: true }));
    }, step.code);
    await page.getByRole("button", { name: "Verify", exact: true }).click();
  }
  await expect(page.locator(".admin-table tbody tr").filter({ hasText: username }).getByText("Suspended")).toBeVisible();

  // Read-only analytics and the audit trail.
  await page.getByRole("link", { name: "Financial Analytics" }).click();
  await expect(page.getByRole("heading", { name: /Financial Analytics/ })).toBeVisible();
  await expect(page.getByText("Read-only").first()).toBeVisible();
  await page.getByRole("link", { name: "Activity Logs" }).click();
  await expect(page.getByText("user suspended").first()).toBeVisible();
  await page.screenshot({ path: resolve("../docs/admin-audit.png"), fullPage: true });
  expect(errors).toEqual([]);
});
