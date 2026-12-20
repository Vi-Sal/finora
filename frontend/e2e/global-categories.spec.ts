import { test, expect, type Page } from "@playwright/test";

async function adminSignIn(page: Page) {
  const admin = await (await page.request.get("/__fixture/admin")).json();
  await page.goto("/");
  await page.getByLabel("Username").fill(admin.username);
  await page.getByLabel("Password", { exact: true }).fill(admin.password);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Administrator verification" })).toBeVisible();
  const { code } = await (await page.request.get("/__fixture/telegram/code")).json();
  await page.getByLabel("Digit 1").focus();
  await page.evaluate((c) => {
    const data = new DataTransfer();
    data.setData("text", c);
    document.activeElement!.dispatchEvent(new ClipboardEvent("paste", { clipboardData: data, bubbles: true }));
  }, code);
  await page.getByRole("button", { name: "Verify and continue" }).click();
  await expect(page.getByRole("heading", { name: "Platform overview" })).toBeVisible();
}

// Finora 2.1: the administrator adds a global category and every user can pick it.
test("administrator's global category is selectable by users and locked for them", async ({ browser }) => {
  const name = "Tuk-tuk " + Date.now().toString().slice(-6);
  const adminContext = await browser.newContext();
  const admin = await adminContext.newPage();
  await adminSignIn(admin);
  await admin.getByRole("link", { name: "Global Categories" }).click();
  await expect(admin.getByRole("heading", { name: "Global Categories" })).toBeVisible();
  await admin.getByRole("button", { name: "New category" }).click();
  const dialog = admin.getByRole("dialog");
  await dialog.getByLabel("Name").fill(name);
  await dialog.getByLabel("Type").selectOption("EXPENSE");
  await dialog.getByRole("button", { name: "Add for everyone" }).click();
  await expect(dialog).not.toBeVisible();
  await expect(admin.getByRole("cell", { name, exact: true })).toBeVisible();
  await adminContext.close();

  // A user records an expense with it.
  const userContext = await browser.newContext();
  const page = await userContext.newPage();
  await page.goto("/__fixture/login");
  for (let i = 0; i < 3; i++) await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByLabel("Opening balance").fill("100");
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByRole("button", { name: "Open dashboard" }).click();
  await page.getByRole("button", { name: "Quick add", exact: true }).click();
  const add = page.getByRole("dialog");
  await add.getByRole("textbox", { name: "Amount", exact: true }).fill("2");
  await add.getByLabel("Title", { exact: true }).fill("Ride home");
  await add.getByLabel("Category").selectOption({ label: name });
  await add.getByRole("button", { name: "Save transaction" }).click();
  await expect(add).not.toBeVisible();

  // In Settings it's marked Global, with no Edit or Archive for the user.
  await page.goto("/settings");
  const row = page.locator(".category-list .item-link").filter({ hasText: name });
  await expect(row.getByText("Global", { exact: true })).toBeVisible();
  await expect(row.getByRole("button")).toHaveCount(0);
  await userContext.close();

  // Back in the console: the built-in defaults are listed and usage is counted (no amounts).
  const again = await browser.newContext();
  const console2 = await again.newPage();
  await adminSignIn(console2);
  await console2.goto("/admin/categories");
  const salary = console2.locator(".admin-table tbody tr").filter({ has: console2.getByRole("cell", { name: /^Salary/ }) });
  await expect(salary.getByText("Built-in")).toBeVisible();
  const used = console2.locator(".admin-table tbody tr").filter({ hasText: name });
  await expect(used.locator("td").nth(2)).toContainText("1");
  await expect(used).not.toContainText("$");
  const language = console2.locator(".language-picker select");
  await language.selectOption("km");
  await expect(console2.getByRole("heading", {name:"ប្រភេទរួម"})).toBeVisible();
  await expect(console2.getByRole("cell", {name:/^ប្រាក់ខែ/})).toBeVisible();
  await expect(used).toBeVisible();
  await expect.poll(async () => (await (await console2.request.get("/api/v1/preferences")).json()).language).toBe("km");
  await language.selectOption("en");
  await expect.poll(async () => (await (await console2.request.get("/api/v1/preferences")).json()).language).toBe("en");
  await again.close();
});
