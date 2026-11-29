import { afterEach, describe, it, expect, vi } from "vitest";
import { render, screen, cleanup } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { TelegramCard } from "./Telegram";

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

function show(status: Record<string, unknown>) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => ({
      ok: true,
      text: async () =>
        JSON.stringify({
          configured: true,
          problem: null,
          bot_username: "FinoraPeronalFinanceBot",
          bot_url: "https://t.me/FinoraPeronalFinanceBot",
          ...status,
        }),
    })),
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <TelegramCard />
    </QueryClientProvider>,
  );
}

describe("Telegram integration card", () => {
  it("explains that Telegram is connected during sign-up, not here", async () => {
    show({ status: "NOT_CONNECTED" });
    expect(await screen.findByText(/connected and verified when you create or upgrade/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Connect Telegram/ })).toBeNull();
    expect(screen.getByText("Not connected")).toBeInTheDocument();
    expect(screen.getByText("@FinoraPeronalFinanceBot")).toBeInTheDocument();
  });
  it("asks the signed-in user to approve a pending Telegram account", async () => {
    show({
      status: "PENDING",
      link: {
        pending_first_name: "Dara",
        pending_username: "dara_tg",
        approval_expires_at: new Date(Date.now() + 240000).toISOString(),
      },
    });
    expect(await screen.findByRole("button", { name: /Approve connection/ })).toBeInTheDocument();
    expect(screen.getByText(/@dara_tg/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Decline" })).toBeInTheDocument();
  });
  it("explains when the server is not configured", async () => {
    show({ configured: false, problem: "TELEGRAM_BOT_TOKEN is not configured.", status: "NOT_CONNECTED" });
    expect(await screen.findByText(/isn't configured/)).toBeInTheDocument();
  });
});
