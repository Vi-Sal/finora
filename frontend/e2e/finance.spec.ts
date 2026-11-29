import { test, expect } from "@playwright/test";
import { resolve } from "node:path";
const sizes = [320, 375, 390, 430, 768, 1024, 1440, 1920];
test("login, theme, public demo and responsive shell", async ({ page }) => {
  await page.goto("/");
  await expect(
    page.getByRole("heading", { name: "Welcome to Finora" }),
  ).toBeVisible();
  await expect(
    page.getByRole("link", { name: "Continue with Google" }),
  ).toHaveAttribute("href", "/oauth2/authorization/google");
  await page.getByRole("button", { name: "dark theme" }).click();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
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
  await expect(
    page.getByRole("heading", { name: "Welcome to Finora" }),
  ).toBeVisible();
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
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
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
test("sign up, one-time password, forced change and onboarding", async ({
  page,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  const name = "user" + Date.now().toString(36);
  await page.goto("/");
  await page.getByRole("button", { name: "Create account" }).click();
  await page.getByLabel("Full name").fill("Dara Sok");
  await page.getByLabel("Username").fill(name);
  await page.getByLabel("Email").fill(name + "@example.invalid");
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(
    page.getByRole("heading", { name: "Check your email" }),
  ).toBeVisible();
  const mail = await (await page.request.get("/__fixture/mail")).json();
  expect(mail.one_time_password).toHaveLength(10);
  await page.getByRole("button", { name: "Go to sign in" }).click();
  await page.getByLabel("Username or email").fill(name);
  await page.getByLabel("Password").fill(mail.one_time_password);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(
    page.getByRole("heading", { name: "Choose your password" }),
  ).toBeVisible();
  // Financial APIs stay closed until the password is changed.
  expect((await page.request.get("/api/v1/wallets")).status()).toBe(403);
  // The one-time password was just used to sign in, so it is not asked for again.
  await expect(page.getByLabel("Current password")).toHaveCount(0);
  await page.getByLabel("New password", { exact: true }).fill("Glacier-2026-safe");
  await page.getByLabel("Confirm new password").fill("Glacier-2026-safe");
  await page.getByRole("button", { name: "Set password and continue" }).click();
  await expect(page.getByRole("heading", { name: /Welcome, Dara/ })).toBeVisible();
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
  // Signing in from another browser signs this one out on its next request.
  const other = await page.context().browser()!.newContext({
    baseURL: "http://127.0.0.1:18080",
  });
  const second = await other.newPage();
  await second.goto("/");
  await second.getByLabel("Username or email").fill(name);
  await second.getByLabel("Password").fill("Glacier-2026-safe");
  await second.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(
    second.getByRole("heading", { name: /Welcome, Dara/ }),
  ).toBeVisible();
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
