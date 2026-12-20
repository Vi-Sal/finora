import { LanguagePicker } from "../../i18n/LanguagePicker";
import { tr } from "../../i18n/core";
import { useState } from "react";
import { ArrowLeft, Wallet, Target, Check } from "lucide-react";
import { api, useData } from "../../services/api";
import { useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "react-router-dom";
import { Brand } from "../../components/glass/System";
import { localToday, range } from "../../utils/format";
import type { Profile, Datum } from "../../types";
export default function Onboarding({ user }: { user: Profile }) {
  const [step, setStep] = useState(0),
    [currency, cur] = useState("USD"),
    [walletCurrency, setWalletCurrency] = useState("USD"),
    [name, setName] = useState("Cash USD"),
    [type, setType] = useState("CASH"),
    [balance, setBalance] = useState(""),
    [plan, setPlan] = useState("Skip"),
    [title, setTitle] = useState(""),
    [amount, setAmount] = useState(""),
    [targetDate, setTargetDate] = useState(localToday()),
    [busy, pending] = useState(false),
    [error, err] = useState("");
  const wallets = useData<Datum[]>("/wallets");
  const client = useQueryClient(),
    go = useNavigate();
  const advance = async () => {
    pending(true);
    err("");
    try {
      if (step === 4) {
        const dates = range("This month");
        await api("/onboarding", "POST", {
          currency,
          wallet: {
            name,
            type,
            currency: walletCurrency,
            opening_balance: balance || "0",
          },
          goal:
            plan === "Goal"
              ? {
                  name: title,
                  currency: walletCurrency,
                  target_amount: amount,
                  target_date: targetDate,
                }
              : null,
          budget:
            plan === "Budget"
              ? {
                  name: title,
                  currency: walletCurrency,
                  amount,
                  start_date: dates.from,
                  end_date: dates.to,
                }
              : null,
        });
        await client.invalidateQueries();
        go("/dashboard", { replace: true });
      } else setStep(step + 1);
    } catch (e) {
      err((e as Error).message);
    } finally {
      pending(false);
    }
  };
  return (
    <main className="onboarding">
      <Brand />
      <LanguagePicker account />
      <section className="card">
        <div className="steps">
          {[0, 1, 2, 3, 4].map((s) => (
            <i key={s} className={s <= step ? "active" : ""} />
          ))}
        </div>
        <div className="feature-icon">
          {step < 2 ? <Check /> : step < 4 ? <Wallet /> : <Target />}
        </div>
        <h1>
          {
            [
              tr("Welcome, ") + user.full_name.split(" ")[0],
              tr("Choose your base currency"),
              tr("Create your first wallet"),
              tr("Your opening balance"),
              tr("Plan your first month"),
            ][step]
          }
        </h1>
        <p>
          {
            [
              tr("Set up your private financial workspace."),
              tr("Finora uses this currency for your dashboard."),
              tr("Choose a wallet you use every day."),
              wallets.data?.length
                ? tr("Your wallet is ready. Continue to planning.")
                : tr("Enter the amount already in this wallet."),
              tr("Start with a saving goal or spending limit."),
            ][step]
          }
        </p>
        <form
          className="form"
          onSubmit={(e) => {
            e.preventDefault();
            void advance();
          }}
        >
          {step === 0 && user.username && <span>{user.username}</span>}
          {step === 1 && (
            <label>
              {tr("Base currency")}
              <select
                value={currency}
                onChange={(e) => {
                  cur(e.target.value);
                  setWalletCurrency(e.target.value);
                  setName("Cash " + e.target.value);
                }}
              >
                <option>USD</option>
                <option>KHR</option>
              </select>
            </label>
          )}
          {step === 2 && (
            <>
              <label>
                {tr("Wallet name")}
                <input
                  required
                  value={name}
                  maxLength={100}
                  onChange={(e) => setName(e.target.value)}
                />
              </label>
              <label>
                {tr("Wallet currency")}
                <select
                  value={walletCurrency}
                  onChange={(e) => setWalletCurrency(e.target.value)}
                >
                  <option>USD</option>
                  <option>KHR</option>
                </select>
              </label>
              <label>
                {tr("Type")}
                <select value={type} onChange={(e) => setType(e.target.value)}>
                  {[
                    "CASH",
                    "BANK_ACCOUNT",
                    "E_WALLET",
                    "SAVINGS_ACCOUNT",
                    "OTHER",
                  ].map((v) => (
                    <option key={v} value={v}>{tr(v)}</option>
                  ))}
                </select>
              </label>
            </>
          )}
          {step === 3 && !wallets.data?.length && (
            <label>
              {tr("Opening balance (")}{walletCurrency})
              <input
                type="number"
                min="0"
                step=".0001"
                placeholder="0.00"
                value={balance}
                onChange={(e) => setBalance(e.target.value)}
              />
            </label>
          )}
          {step === 4 && (
            <>
              <label>
                {tr("Optional plan")}
                <select value={plan} onChange={(e) => setPlan(e.target.value)}>
                  {["Skip", "Goal", "Budget"].map((v) => (
                    <option key={v} value={v}>{tr(v)}</option>
                  ))}
                </select>
              </label>
              {plan !== "Skip" && (
                <>
                  <label>
                    {tr("Name")}
                    <input
                      required
                      value={title}
                      onChange={(e) => setTitle(e.target.value)}
                    />
                  </label>
                  <label>
                    {tr("Amount")}
                    <input
                      required
                      type="number"
                      min=".0001"
                      step=".0001"
                      value={amount}
                      onChange={(e) => setAmount(e.target.value)}
                    />
                  </label>
                  {plan === "Goal" && (
                    <label>
                      {tr("Target date")}
                      <input
                        type="date"
                        required
                        value={targetDate}
                        onChange={(e) => setTargetDate(e.target.value)}
                      />
                    </label>
                  )}
                </>
              )}
            </>
          )}
          {error && <p className="error">{error}</p>}
          <div className="actions">
            {step > 0 && step !== 4 && (
              <button
                type="button"
                className="secondary"
                onClick={() => setStep(step - 1)}
              >
                <ArrowLeft size={16} /> {tr("Back")}
              </button>
            )}
            <button disabled={busy || wallets.isLoading} className="primary">
              {busy ? tr("Saving…") : step === 4 ? tr("Open dashboard") : tr("Continue")}
            </button>
          </div>
        </form>
      </section>
    </main>
  );
}
