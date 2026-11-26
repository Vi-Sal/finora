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
