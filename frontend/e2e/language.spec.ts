import { test, expect } from "@playwright/test";

test("language switches without losing form input and persists per account", async ({page}) => {
  await page.goto("/");
  await page.getByLabel("Username").fill("testuser");
  const picker = page.locator(".language-picker select");
  await picker.selectOption("km");
  await expect(page.getByRole("heading", {name:"សូមស្វាគមន៍មកវិញ"})).toBeVisible();
  await expect(page.getByLabel("ឈ្មោះអ្នកប្រើ")).toHaveValue("testuser");
  await page.reload();
  await expect(picker).toHaveValue("km");
  await picker.selectOption("en");
  await page.goto("/__fixture/login");
  for (let i=0;i<4;i++) await page.getByRole("button",{name:"Continue",exact:true}).click();
  await page.getByRole("button",{name:"Open dashboard"}).click();
  await expect(page.getByRole("heading",{name:"Dashboard", exact:true})).toBeVisible();
  await picker.selectOption("km");
  await expect(page.getByRole("heading",{name:"ផ្ទាំងគ្រប់គ្រង",exact:true})).toBeVisible();
  await expect.poll(async () => (await (await page.request.get("/api/v1/preferences")).json()).language).toBe("km");
  await page.evaluate(() => localStorage.clear());
  await page.reload();
  await expect(page.locator("html")).toHaveAttribute("lang","km");
  await expect(page.getByRole("link",{name:"កាបូបប្រាក់", exact:true}).first()).toBeVisible();
  await page.setViewportSize({width:390,height:844});
  for (const path of ["/dashboard","/wallets","/budgets","/savings","/recurring","/transactions","/financial-health","/analytics","/calendar","/settings","/settings/appearance"]) {
    await page.goto(path);
    await expect(page.locator("h1").first()).toBeVisible();
    await expect(picker).toHaveValue("km");
    await page.evaluate(() => document.fonts.ready);
    expect.soft(await page.evaluate(() => document.documentElement.scrollWidth),path).toBeLessThanOrEqual(390);
    if (path === "/dashboard") {
      await expect(page.getByText("សមតុល្យប្រចាំថ្ងៃ", { exact: true })).toBeVisible();
    }
    if (path === "/calendar") {
      await expect(page.locator("h2").first()).toHaveText(/[\u1780-\u17ff]/);
    }
  }
  await picker.selectOption("en");
  await expect(page.getByRole("heading",{name:"Make Finora Yours"})).toBeVisible();
});

test("Khmer category labels keep their IDs and reports download in Khmer", async ({page}) => {
  await page.goto("/__fixture/login");
  for (let i = 0; i < 4; i++) await page.getByRole("button", { name:"Continue", exact:true }).click();
  await page.getByRole("button",{name:"Open dashboard"}).click();
  await expect(page.getByRole("heading",{name:"Dashboard", exact:true})).toBeVisible();
  await page.locator(".language-picker select").selectOption("km");
  await page.getByRole("button", {name:"បន្ថែមរហ័ស",exact:true}).click();
  const add = page.getByRole("dialog");
  const food = add.locator("option").filter({hasText:"អាហារ និងភេសជ្ជៈ"});
  const categories = await (await page.request.get("/api/v1/categories")).json();
  await expect(food).toHaveAttribute("value", categories.find((c:{name:string})=>c.name === "Food & dining").id);
  await page.keyboard.press("Escape");
  await expect(add).not.toBeVisible();
  // A new account has no finalized observations. Simulate only the monthly report responses.
  await page.route("**/financial-health/reports", route => route.fulfill({json:[{observation:{end:"2026-10-31"}}]}));
  await page.route("**/financial-health/reports/2026-10/khmer-lines", route => route.fulfill({json:["Finora | សុខភាពហិរញ្ញវត្ថុ", "របាយការណ៍ប្រចាំខែ | 2026-10"]}));
  await page.goto("/financial-health");
  await page.getByRole("button",{name:"របាយការណ៍",exact:true}).click();
  const downloading = page.waitForEvent("download", {timeout:10000});
  await page.getByRole("button",{name:/ទាញយក PDF/}).click();
  const download = await downloading;
  expect(download.suggestedFilename()).toBe("finora-health-2026-10-km.pdf");
  expect(await download.failure()).toBeNull();
});
