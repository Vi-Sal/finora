import { defineConfig } from "@playwright/test";
export default defineConfig({
  testDir: "./e2e",
  workers: 1,
  timeout: 90000,
  use: {
    baseURL: "http://127.0.0.1:18080",
    viewport: { width: 1440, height: 960 },
    launchOptions: { executablePath: process.env.CHROME_PATH || undefined },
  },
  reporter: "list",
});
