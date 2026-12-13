import { afterEach, beforeEach, describe, it, expect, vi } from "vitest";
import { render, screen, fireEvent, cleanup } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { MemoryRouter } from "react-router-dom";
import Login from "../features/auth/Login";
import { passwordProblem } from "../features/auth/ChangePassword";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { useUI } from "../stores/ui";
import { ErrorBox, ThemeSwitch } from "../components/glass/System";
import {
  GoalProgress,
  PeriodFilter,
  TransactionsList,
} from "../features/dashboard/Overview";
import { money, range, subtractDecimal } from "../utils/format";
afterEach(cleanup);
beforeEach(() => {
  useUI.setState({ privacy: false });
  Object.defineProperty(window, "matchMedia", {
    value: () => ({
      matches: false,
      addEventListener() {},
      removeEventListener() {},
    }),
    configurable: true,
  });
});
describe("financial presentation", () => {
  it("formats the maximum monetary magnitude without floating point loss", () => {
    expect(money("999999999999999.9949")).toBe("$999,999,999,999,999.99");
    expect(money("1200.5000", "KHR")).toBe("៛1,201");
    expect(money(null)).toBe("Unavailable");
    expect(money("0")).toBe("$0.00");
  });
  it("subtracts reserved funds exactly", () => {
    expect(subtractDecimal("0.3000", "0.1")).toBe("0.20000000");
    expect(money(subtractDecimal("100.0000", "60.0000"))).toBe("$40.00");
    expect(money(subtractDecimal("5", "7.5"))).toBe("−$2.50");
    expect(subtractDecimal("abc", "1")).toBeNull();
  });
  it("signs in with username and password only, and gates Connect Telegram on valid fields", async () => {
    const calls: string[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string, init?: RequestInit) => {
        calls.push(`${init?.method || "GET"} ${url}`);
        if (url.endsWith("/auth/register/status"))
          return { ok: false, status: 404, text: async () => JSON.stringify({ detail: "none" }) };
        if (url.endsWith("/auth/csrf"))
          return { ok: true, json: async () => ({ header: "X-XSRF-TOKEN", token: "t" }) };
        if (url.endsWith("/auth/username/check"))
          return { ok: true, status: 200, text: async () => JSON.stringify({ available: true }) };
        return { ok: true, status: 200, text: async () => "{}" };
      }),
    );
    render(
      <QueryClientProvider client={new QueryClient()}>
        <MemoryRouter>
          <Login />
        </MemoryRouter>
      </QueryClientProvider>,
    );
    expect(screen.getByLabelText("Username")).toBeInTheDocument();
    expect(screen.getByLabelText("Password")).toHaveAttribute("type", "password");
    expect(screen.queryByText(/Google/)).toBeNull();
    expect(screen.queryByLabelText(/email/i)).toBeNull();
    expect(screen.getByText("Forgot password?")).toBeInTheDocument();
    expect(screen.getByText("Explore demo")).toHaveAttribute("href", "/demo");
    fireEvent.click(screen.getByText("Create an account"));
    const connect = await screen.findByRole("button", { name: /Connect Telegram/ });
    expect(connect).toBeDisabled();
    expect(screen.queryByLabelText(/email/i)).toBeNull();
    fireEvent.change(screen.getByLabelText("Full name"), { target: { value: "សុខ ដារ៉ា" } });
    expect(connect).toBeDisabled(); // username still missing
    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "dara" } });
    expect(await screen.findByText("Use 5 to 32 characters.")).toBeInTheDocument();
    expect(connect).toBeDisabled();
    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "@dara_sok" } });
    expect(connect).toBeDisabled(); // availability is still being checked
    expect(await screen.findByText("✓ Available", {}, { timeout: 2000 })).toBeInTheDocument();
    expect(connect).toBeEnabled();
    expect(calls.some((c) => c.includes("/auth/username/check"))).toBe(true);
    vi.unstubAllGlobals();
  });
  it("checks new passwords before sending them", () => {
    expect(passwordProblem("Glacier", "Glacier")).toMatch(/8/);
    expect(passwordProblem("Glacier-26", "Glacier-26")).toBe("");
    expect(passwordProblem("aaaaaaaaaaaaaaaa", "aaaaaaaaaaaaaaaa")).toMatch(/predictable/);
    expect(passwordProblem("dara_sok river walk", "dara_sok river walk", "@dara_sok")).toMatch(/username/);
    expect(passwordProblem("correct horse battery", "correct horse batter")).toMatch(/match/);
    expect(passwordProblem("x".repeat(129), "x".repeat(129))).toMatch(/128/);
    expect(passwordProblem("correct horse battery", "correct horse battery")).toBe("");
    expect(passwordProblem("ពាក្យសម្ងាត់វែងល្អណាស់ណា", "ពាក្យសម្ងាត់វែងល្អណាស់ណា")).toBe("");
  });
  it("changes theme and persists appearance", () => {
    render(<ThemeSwitch />);
    fireEvent.click(screen.getByLabelText("dark theme"));
    expect(document.documentElement.dataset.appearance).toBe("dark");
    expect(document.documentElement.dataset.theme).toBe("glacier");
    expect(localStorage.getItem("finora-theme")).toBe("dark");
  });
  it("hides goals and recent transaction values in privacy mode", () => {
    useUI.setState({ privacy: true });
    render(
      <>
        <GoalProgress
          goal={{
            name: "Trip",
            target_amount: "500",
            allocated: "100",
            currency: "USD",
          }}
        />
        <TransactionsList
          items={[
            {
              id: "1",
              title: "Lunch",
              type: "EXPENSE",
              amount: "5.00",
              currency: "USD",
            },
          ]}
        />
      </>,
    );
    expect(document.body.textContent).not.toContain("$");
    expect(screen.queryByRole("progressbar")).toBeNull();
  });
  it("supports custom dates and preset selection", () => {
    const setPeriod = vi.fn(),
      setDates = vi.fn();
    render(
      <PeriodFilter
        period="Custom"
        from="2025-01-01"
        to="2025-02-01"
        setPeriod={setPeriod}
        setDates={setDates}
      />,
    );
    fireEvent.change(screen.getByLabelText("To date"), {
      target: { value: "2025-03-01" },
    });
    expect(setDates).toHaveBeenCalledWith("2025-01-01", "2025-03-01");
    expect(range("This month").from.endsWith("-01")).toBe(true);
  });
  it("shows recoverable errors and retry action", () => {
    const retry = vi.fn();
    render(<ErrorBox error={Error("Unable to load records")} retry={retry} />);
    fireEvent.click(screen.getByText("Retry"));
    expect(retry).toHaveBeenCalledOnce();
    expect(screen.getByRole("alert")).toHaveTextContent(
      "Unable to load records",
    );
  });
});
