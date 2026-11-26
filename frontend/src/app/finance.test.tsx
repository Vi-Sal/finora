import { afterEach, beforeEach, describe, it, expect, vi } from "vitest";
import { render, screen, fireEvent, cleanup } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { MemoryRouter } from "react-router-dom";
import Login from "../features/auth/Login";
import { useUI } from "../stores/ui";
import { ErrorBox, ThemeSwitch } from "../components/glass/System";
import {
  GoalProgress,
  PeriodFilter,
  TransactionsList,
} from "../features/dashboard/Overview";
import { money, range } from "../utils/format";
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
  it("offers Google login and an explicit demo", () => {
    render(
      <MemoryRouter>
        <Login />
      </MemoryRouter>,
    );
    expect(screen.getByText("Continue with Google")).toHaveAttribute(
      "href",
      "/oauth2/authorization/google",
    );
    expect(screen.getByText("Explore demo")).toHaveAttribute("href", "/demo");
  });
  it("changes theme and persists appearance", () => {
    render(<ThemeSwitch />);
    fireEvent.click(screen.getByLabelText("dark theme"));
    expect(document.documentElement.dataset.theme).toBe("dark");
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
