import { test, expect } from "@playwright/test";

// Finora 2.0: Appearance Studio switches themes live, saves to the account and survives a reload.
test("Appearance Studio switches Glacier and RetroPop, persists and resets", async ({ page }) => {
  await page.goto("/__fixture/login");
  for (let i = 0; i < 4; i++) await page.getByRole("button", { name: "Continue", exact: true }).click();
  await page.getByRole("button", { name: "Open dashboard" }).click();
  const html = page.locator("html");
  // Glacier Liquid Glass is the default.
  await expect(html).toHaveAttribute("data-theme", "glacier");
  await expect(html).toHaveAttribute("data-glass", "balanced");

  await page.getByRole("link", { name: "Appearance Studio" }).click();
  await expect(page).toHaveURL(/\/settings\/appearance$/);
  await expect(page.getByRole("heading", { name: "Make Finora Yours" })).toBeVisible();

  const glass = page.getByRole("radiogroup", { name: "Glass" });
  await glass.getByRole("radio", { name: "Immersive" }).click();
  await expect(html).toHaveAttribute("data-glass", "immersive");

  await page.getByRole("radiogroup", { name: "Theme" }).getByRole("radio", { name: /RetroPop/ }).click();
  await expect(html).toHaveAttribute("data-theme", "retropop");
  await expect(html).toHaveAttribute("data-glass", "off");
  await page.getByRole("radiogroup", { name: "Background" }).getByRole("radio", { name: /Comic Paper/ }).click();
  await expect(html).toHaveAttribute("data-background", "comic-paper");
  await page.getByRole("radiogroup", { name: "Appearance" }).getByRole("radio", { name: "Dark" }).click();
  await expect(html).toHaveAttribute("data-appearance", "dark");
  await expect(page.getByText("Saved to your account on every device")).toBeVisible();

  // Saved server-side: a reload with an empty device cache still shows RetroPop dark.
  await page.evaluate(() => localStorage.clear());
  await page.reload();
  await expect(page.getByRole("heading", { name: "Make Finora Yours" })).toBeVisible();
  await expect(html).toHaveAttribute("data-theme", "retropop");
  await expect(html).toHaveAttribute("data-appearance", "dark");
  await expect(html).toHaveAttribute("data-background", "comic-paper");
  const saved = await (await page.request.get("/api/v1/account/appearance")).json();
  expect(saved.theme).toBe("RETRO_ARCADE");
  expect(saved.backgrounds.RETRO_ARCADE).toBe("COMIC_PAPER");

  // RetroPop pages stay within a phone viewport.
  await page.setViewportSize({ width: 390, height: 844 });
  for (const path of ["/dashboard", "/settings/appearance"]) {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  }
  await page.setViewportSize({ width: 1280, height: 900 });

  // Switching back to Glacier restores its own background choice.
  await page.getByRole("radiogroup", { name: "Theme" }).getByRole("radio", { name: /Glacier/ }).click();
  await expect(html).toHaveAttribute("data-theme", "glacier");
  await expect(html).toHaveAttribute("data-glass", "immersive");
  await expect(html).toHaveAttribute("data-background", "glacier-flow");

  await page.getByRole("button", { name: "Reset…" }).click();
  await page.getByRole("button", { name: "Reset appearance" }).click();
  await expect(html).toHaveAttribute("data-glass", "balanced");
  await expect.poll(async () => (await (await page.request.get("/api/v1/account/appearance")).json()).glass_intensity).toBe("BALANCED");
});
