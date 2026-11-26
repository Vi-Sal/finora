import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";
import tailwind from "@tailwindcss/vite";
export default defineConfig({
  plugins: [react(), tailwind()],
  server: {
    proxy: Object.fromEntries(
      ["/api", "/oauth2", "/login/oauth2", "/actuator"].map((path) => [
        path,
        "http://localhost:8080",
      ]),
    ),
  },
  test: {
    environment: "jsdom",
    include: ["src/**/*.test.tsx", "src/**/*.test.ts"],
  },
});
