import { LanguagePicker } from "../../i18n/LanguagePicker";
import { insight, tr } from "../../i18n/core";
import {HealthWidget} from "../financial-health/Health";
import { Trends } from "./Trends";
import {
  GlassDropdown,
  GlassDatePicker,
  GlassPopover,
  GlassTooltip,
} from "../../components/glass/Controls";
import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import {
  Wallet,
  ArrowDownLeft,
  ArrowUpRight,
  Layers3,
  SlidersHorizontal,
  CalendarDays,
  ChevronRight,
  ShieldCheck,
  Eye,
  EyeOff,
  Target,
  ReceiptText,
  ArrowLeftRight,
} from "lucide-react";
import { motion } from "motion/react";
import type { Datum, Summary, Page, Currency } from "../../types";
import { useData, params } from "../../services/api";
import { useUI } from "../../stores/ui";
import { iso, range, money, shortDate, label } from "../../utils/format";
import { Card, Empty, ErrorBox, GlassSkeleton } from "../../components/glass/System";
import { FinanceChart } from "../../components/charts/FinanceChart";
import { useWorkspace } from "../../app/context";
import { Mascot } from "../../components/theme/Illustrations";
import { subMonths, startOfMonth } from "date-fns";
export function PeriodFilter({
  period,
  setPeriod,
  from,
  to,
  setDates,
}: {
  period: string;
  setPeriod: (v: string) => void;
  from: string;
  to: string;
  setDates: (a: string, b: string) => void;
}) {
  return (
    <div className="period">
      <CalendarDays size={16} />
      <GlassDropdown
        aria-label={tr("Financial period")}
        value={period}
        onChange={(e) => setPeriod(e.target.value)}
      >
        {[
          "This week",
          "This month",
          "Last month",
          "Last 3 months",
          "Last 6 months",
          "This year",
          "Custom",
        ].map((v) => (
          <option key={v} value={v}>{tr(v)}</option>
        ))}
      </GlassDropdown>
      {period === "Custom" && (
        <>
          <GlassDatePicker
            aria-label={tr("From date")}
            value={from}
            onChange={(e) => setDates(e.target.value, to)}
          />
          <GlassDatePicker
            aria-label={tr("To date")}
            value={to}
            onChange={(e) => setDates(from, e.target.value)}
          />
        </>
      )}
    </div>
  );
}
export function TransactionsList({
  items,
  onClick,
}: {
  items: Datum[];
  onClick?: (v: Datum) => void;
}) {
  const hide = useUI((s) => s.privacy);
  return items.length ? (
    <div className="tx-list">
      {items.map((r, i) => {
        const dir =
            r.direction == null
              ? r.type === "INCOME"
                ? 1
                : r.type === "EXPENSE"
                  ? -1
                  : 0
              : r.type === "TRANSFER"
                ? 0
                : Number(r.direction),
          positive = dir > 0;
        return (
          <button
            key={String(r.id || i)}
            onClick={() => onClick?.(r)}
            className="tx-row"
          >
            <span
              className={
                "glyph " + (positive ? "green" : dir < 0 ? "coral" : "blue")
              }
            >
              {positive ? (
                <ArrowDownLeft />
              ) : dir < 0 ? (
                <ArrowUpRight />
              ) : (
                <Wallet />
              )}
            </span>
            <span>
              <strong>{r.title}</strong>
              <small>
                {r.wallet_name} · {shortDate(r.transaction_date)}
              </small>
            </span>
            <b className={positive ? "positive" : ""}>
              {hide
                ? "••••"
                : (positive ? "+" : dir < 0 ? "−" : "") +
                  money(r.amount, r.currency)}
            </b>
          </button>
        );
      })}
    </div>
  ) : (
    <Empty title={tr("No transactions yet")} mascot="budget">
      {tr("Record income or an expense to start your history.")}
    </Empty>
  );
}
export function GoalProgress({ goal }: { goal: Datum }) {
  const hide = useUI((s) => s.privacy),
    pct = Number(
      goal.progress ??
        (Number(goal.allocated) / Number(goal.target_amount)) * 100,
    );
  return (
    <div className="goal-progress">
      <span className="glyph violet">
        <Target />
      </span>
      <div>
        <strong>{goal.name}</strong>
        <small>
          {money(goal.allocated, goal.currency, hide)} {tr("of")}{" "}
          {money(goal.target_amount, goal.currency, hide)}
        </small>
        {!hide && <progress value={pct} max="100" />}
      </div>
      <b>{hide ? "••••" : pct.toFixed(0) + "%"}</b>
    </div>
  );
}
export function DashboardCards({
  summary,
  currency,
  cash,
  categories,
  goals,
  recent,
  demo = false,
  onDrill,
  afterMetrics,
}: {
  /** undefined while loading: each block shows its own placeholder and fills in as data arrives. */
  summary?: Summary;
  currency: Currency;
  cash?: Datum[];
  categories?: Datum[];
  goals?: Datum[];
  recent?: Datum[];
  demo?: boolean;
  onDrill: (path: string) => void;
  /** Rendered between the headline metrics and the charts (Financial Health on the dashboard). */
  afterMetrics?: import("react").ReactNode;
}) {
  const { privacy, setPrivacy } = useUI();
  const fmt = (v: unknown) => money(v, currency, privacy);
  const metrics = [
    {
      name: "Income",
      key: "income",
      icon: ArrowDownLeft,
      color: "green",
      path: "/transactions?type=INCOME",
    },
    {
      name: "Expenses",
      key: "expenses",
      icon: ArrowUpRight,
      color: "coral",
      path: "/transactions?type=EXPENSE",
    },
    {
      name: "Savings rate",
      key: "savings_rate",
      icon: Layers3,
      color: "violet",
      path: "/savings",
    },
  ] as const;
  return (
    <>
      {!summary ? (
        <div className="metric-grid">
          {[0, 1, 2, 3].map((i) => (
            <div className={i === 0 ? "balance-card" : "card metric"} key={i}>
              <GlassSkeleton />
            </div>
          ))}
        </div>
      ) : (
      <div className="metric-grid">
        <div className="balance-card">
          <div className="balance-top">
            <Wallet size={18} /> {tr("Total balance")}
            <button
              aria-label={tr("Toggle balance privacy")}
              onClick={() => setPrivacy(!privacy)}
            >
              {privacy ? <EyeOff size={16} /> : <Eye size={16} />}
            </button>
          </div>
          <button className="balance-value" onClick={() => onDrill("/wallets")}>
            <motion.span
              key={fmt(summary.balance)}
              initial={{ opacity: 0.65 }}
              animate={{ opacity: 1 }}
            >
              {fmt(summary.balance)}
            </motion.span>
          </button>
          <small>
            {!privacy && summary.changes?.balance != null
              ? summary.changes.balance + tr("% vs prior closing balance")
              : tr("Across liquid wallets · ") + currency}
          </small>
        </div>
        {metrics.map(({ name, key, icon: I, color, path }) => {
          const prev = summary.previous[key],
            val = summary[key],
            change = summary.changes
              ? summary.changes[key] == null
                ? null
                : Number(summary.changes[key])
              : val != null && prev != null && Number(prev) !== 0
                ? ((Number(val) - Number(prev)) / Math.abs(Number(prev))) * 100
                : null;
          return (
            <button
              className="card metric"
              key={key}
              onClick={() => onDrill(path)}
              title={
                key === "savings_rate"
                  ? tr("Net cash flow divided by income")
                  : tr("Posted ") + tr(name.toLowerCase()) + tr(" in the selected period")
              }
            >
              <span className={"glyph " + color}>
                <I size={18} />
              </span>
              <span>{tr(name)}</span>
              <strong>
                {key === "savings_rate"
                  ? privacy
                    ? "••••"
                    : val === null
                      ? "—"
                      : Number(val).toFixed(1) + "%"
                  : fmt(val)}
              </strong>
              <small>
                {privacy
                  ? tr("Comparison hidden")
                  : change === null
                    ? tr("No prior comparison")
                    : (change >= 0 ? "+" : "") +
                      change.toFixed(1) +
                      tr("% vs prior period")}
              </small>
            </button>
          );
        })}
      </div>
      )}
      {afterMetrics}
      <div className="dashboard-pair">
        <Card>
          <div className="card-head">
            <div>
              <h2>{tr("Cash flow")}</h2>
            </div>
          </div>
          {cash ? <FinanceChart data={cash} currency={currency} /> : <GlassSkeleton />}
        </Card>
        <Card>
          <div className="card-head">
            <div>
              <h2>{tr("Expenses by category")}</h2>
            </div>
          </div>
          {categories ? (
            <FinanceChart
              data={categories}
              kind="donut"
              currency={currency}
              onCategory={(id) => onDrill("/transactions?category=" + id)}
            />
          ) : (
            <GlassSkeleton />
          )}
        </Card>
      </div>
      <div className="dashboard-pair lower">
        <Card>
          <div className="card-head">
            <h2>{tr("Saving goals")}</h2>
            <button className="text-button" onClick={() => onDrill("/savings")}>
              {tr("View all")} <ChevronRight size={14} />
            </button>
          </div>
          {!goals ? (
            <GlassSkeleton />
          ) : goals.length ? (
            goals.slice(0, 3).map((g, i) => <GoalProgress goal={g} key={i} />)
          ) : (
            <Empty title={tr("A goal starts here")} mascot="penny">
              {tr("Set a target and earmark money from a wallet.")}
            </Empty>
          )}
        </Card>
        <Card>
          <div className="card-head">
            <h2>{tr("Recent transactions")}</h2>
            <button
              className="text-button"
              onClick={() => onDrill("/transactions")}
            >
              {tr("View all")} <ChevronRight size={14} />
            </button>
          </div>
          {recent ? (
            <TransactionsList
              items={recent.slice(0, 4)}
              onClick={(r) => onDrill("/transactions?id=" + r.id)}
            />
          ) : (
            <GlassSkeleton />
          )}
        </Card>
      </div>
      {demo && <span className="sr-only">{tr("Sample financial records")}</span>}
    </>
  );
}
export default function Overview() {
  const { user, prefs, add } = useWorkspace(),
    go = useNavigate(),
    hide = useUI((s) => s.privacy);
  const [period, setPeriod] = useState("This month"),
    [dates, setDates] = useState(
      range("This month", prefs.timezone, prefs.cycle_start, prefs.week_start),
    ),
    [currency, setCur] = useState<Currency>(prefs.currency),
    [wallet, setWallet] = useState(""),
    [filters, setFilters] = useState(false);
  const q = params({ ...dates, currency, wallet }),
    s = useData<Summary>("/dashboard/summary" + q),
    cash = useData<Datum[]>(
      "/dashboard/cash-flow" +
        params({ ...dates, currency, wallet, group: "day" }),
    ),
    cats = useData<Datum[]>("/dashboard/spending-breakdown" + q),
    goals = useData<Datum[]>("/saving-goals"),
    recent = useData<Page>(
      "/transactions" + params({ ...dates, wallet, size: 4, status: "POSTED" }),
    ),
    wallets = useData<Datum[]>("/wallets"),
    insights = useData<Datum[]>("/dashboard/insights" + q),
    upcoming = useData<Datum[]>("/recurring-transactions/upcoming"),
    budgets = useData<Datum[]>("/budgets");
  const all = [
      s,
      cash,
      cats,
      goals,
      recent,
      wallets,
      insights,
      upcoming,
      budgets,
    ],
    error = all.find((x) => x.error);
  return (
    <motion.div initial={{ opacity: 0 }} animate={{ opacity: 1 }}>
      <section className="welcome-hero">
        <div className="welcome-copy">
          <p className="eyebrow">{tr("FINANCIAL OVERVIEW")}</p>
          <h1>{tr("Dashboard")}</h1>
          <p className="greeting">
            {tr("Hey,")} {user.full_name.split(" ")[0]}! <span>{tr("Make every dollar count.")}</span>
          </p>
          <div className="quick-actions" aria-label={tr("Quick actions")}>
            <button type="button" onClick={() => add({ type: "EXPENSE" })}>
              <ArrowUpRight size={16} /> {tr("Add expense")}
            </button>
            <button type="button" onClick={() => add({ type: "INCOME" })}>
              <ArrowDownLeft size={16} /> {tr("Add income")}
            </button>
            <button type="button" onClick={() => add({ type: "TRANSFER" })}>
              <ArrowLeftRight size={16} /> {tr("Transfer")}
            </button>
          </div>
        </div>
        <Mascot name="wallet" size={150} className="hero-mascot" decor />
        <div className="actions hero-filters">
          <PeriodFilter
            period={period}
            setPeriod={(v) => {
              setPeriod(v);
              if (v !== "Custom")
                setDates(
                  range(v, prefs.timezone, prefs.cycle_start, prefs.week_start),
                );
            }}
            {...dates}
            setDates={(from, to) => setDates({ from, to })}
          />
          <button
            className="icon"
            aria-label={tr("Dashboard filters")}
            onClick={() => setFilters(!filters)}
          >
            <SlidersHorizontal size={17} />
          </button>
        </div>
      </section>
      {filters && (
        <div className="filters">
          <label>
            {tr("Wallet")}
            <select value={wallet} onChange={(e) => setWallet(e.target.value)}>
              <option value="">{tr("All wallets")}</option>
              {wallets.isLoading && <GlassSkeleton />}
              {wallets.data
                ?.filter((w) => !w.archived)
                .map((w) => (
                  <option key={String(w.id)} value={String(w.id)}>
                    {w.name}
                  </option>
                ))}
            </select>
          </label>
          <label>
            {tr("Currency")}
            <select
              value={currency}
              onChange={(e) => setCur(e.target.value as Currency)}
            >
              <option>USD</option>
              <option>KHR</option>
            </select>
          </label>
        </div>
      )}
      {s.error ? (
        <ErrorBox error={s.error} retry={() => s.refetch()} />
      ) : (
        <>
          {error && error !== s && (
            <div className="card rate-notice" role="alert">
              <strong>{tr("Part of the dashboard couldn't load.")}</strong>{" "}
              <button className="text-button" onClick={() => error.refetch()}>
                {tr("Retry")}
              </button>
            </div>
          )}
          {s.data && s.data.balance == null && (
            <Link className="card rate-notice" to="/settings">
              <strong>{tr("Add an exchange rate to combine USD and KHR")}</strong>
              <small className="block">
                {tr("You hold wallets in both currencies. Finora never guesses a conversion, so totals stay unavailable until you set a KHR per USD rate in Settings → Exchange rates.")}
              </small>
            </Link>
          )}
          <DashboardCards
            afterMetrics={<HealthWidget />}
            summary={s.data}
            currency={s.data?.currency || currency}
            cash={cash.data}
            categories={cats.data}
            goals={goals.data?.filter((g) => g.status === "ACTIVE")}
            recent={recent.data ? recent.data.items || [] : undefined}
            onDrill={(path) => {
              if (!path.startsWith("/transactions")) {
                go(path);
                return;
              }
              const url = new URL(path, location.origin);
              if (!url.searchParams.has("id")) {
                url.searchParams.set("from", dates.from);
                url.searchParams.set("to", dates.to);
                if (wallet) url.searchParams.set("wallet", wallet);
              }
              go(url.pathname + url.search);
            }}
          />
          <div className="dashboard-pair">
            <Card>
              <h2>
                <ShieldCheck size={19} /> {tr("Safe to spend")}{" "}
                <GlassTooltip description={tr("Estimated liquid cash after earmarks, due bills, saving plans, and your safety buffer.")}>
                  ⓘ
                </GlassTooltip>
              </h2>
              {!s.data ? (
                <GlassSkeleton />
              ) : (
              <>
              <h3>{money(s.data.safe_to_spend, currency, hide)}</h3>
              <GlassPopover title={tr("Planning estimate · calculation")}>
                <dl>
                  {[
                    ["Liquid balance", "balance"],
                    ["Earmarked savings", "reserved"],
                    ["Pending expenses through period end", "obligations"],
                    ["Unfunded saving plans", "planned"],
                    ["Safety buffer", "buffer"],
                    ["Estimated daily allowance", "daily"],
                  ].map(([n, k]) => (
                    <div key={k}>
                      <dt>{tr(n)}</dt>
                      <dd>
                        {money(s.data![k as keyof Summary], currency, hide)}
                      </dd>
                    </div>
                  ))}
                </dl>
              </GlassPopover>
              </>
              )}
            </Card>
            <Card>
              <h2>{tr("Period summary")}</h2>
              {!s.data ? (
                <GlassSkeleton />
              ) : (
              <dl>
                {[
                  ["Net cash flow", "net"],
                  ["Savings contributions", "savings"],
                  ["Available unallocated", "available"],
                  ["Overall budget remaining", "budget_remaining"],
                ].map(([n, k]) => (
                  <div key={k}>
                    <dt>{tr(n)}</dt>
                    <dd>
                      {money(s.data![k as keyof Summary], currency, hide)}
                    </dd>
                  </div>
                ))}
              </dl>
              )}
            </Card>
          </div>
          <div className="dashboard-pair">
            <Card>
              <h2>{tr("Wallet overview")}</h2>
              {wallets.data
                ?.filter((w) => !w.archived)
                .map((w) => (
                  <Link
                    className="item-link"
                    key={String(w.id)}
                    to={"/transactions?wallet=" + w.id}
                  >
                    {w.name}
                    <b>{money(w.balance, w.currency, hide)}</b>
                  </Link>
                ))}
            </Card>
            <Card>
              <h2>{tr("Budget progress")}</h2>
              {budgets.isLoading ? (
                <GlassSkeleton />
              ) : budgets.data?.some((b) => !b.archived) ? (
                budgets.data
                  .filter((b) => !b.archived)
                  .map((b) => (
                    <Link
                      className="item-link"
                      to="/budgets"
                      key={String(b.id)}
                    >
                      {b.name}
                      <b>
                        {hide
                          ? "••••"
                          : b.usage == null
                            ? tr("Unavailable")
                            : b.usage + "%"}
                      </b>
                    </Link>
                  ))
              ) : (
                <Empty title={tr("No budgets yet")} />
              )}
            </Card>
          </div>
          <div className="dashboard-pair">
            <Card>
              <h2>{tr("Upcoming payments")}</h2>
              {upcoming.isLoading ? (
                <GlassSkeleton />
              ) : upcoming.data?.length ? (
                upcoming.data.slice(0, 4).map((o) => (
                  <Link
                    className="item-link"
                    key={String(o.id)}
                    to="/recurring"
                  >
                    <span>
                      {o.title}
                      <small className="block">
                        {shortDate(o.scheduled_date)}
                        {o.type === "INCOME" ? " · expected income" : ""}
                      </small>
                    </span>
                    <b className={o.type === "INCOME" ? "positive" : ""}>
                      {money(o.amount, o.currency, hide)}
                    </b>
                  </Link>
                ))
              ) : (
                <Empty title={tr("No scheduled payments")} />
              )}
            </Card>
            <Card>
              <h2>{tr("Financial insights")}</h2>
              {insights.isLoading ? (
                <GlassSkeleton />
              ) : insights.data?.length ? (
                insights.data.map((i) => (
                  <Link
                    className={"item-link insight " + String(i.tone || "info")}
                    key={String(i.title) + String(i.body)}
                    to={String(i.path)}
                  >
                    <span>
                      <strong>{tr(String(i.title))}</strong>
                      <small className="block">
                        {hide ? tr("Hidden in privacy mode") : insight(String(i.body))}
                      </small>
                    </span>
                    <ChevronRight size={15} />
                  </Link>
                ))
              ) : (
                <Empty title={tr("Insights follow your activity")} />
              )}
            </Card>
          </div>
          <Trends query={q} currency={currency} />
        </>
      )}
    </motion.div>
  );
}
export function Demo() {
  const [detail, setDetail] = useState("");
  const month = range("This month");
  const summary = {
    currency: "USD",
    balance: "12540",
    income: "4200",
    expenses: "2860",
    savings_rate: "31.90",
    previous: { income: "3900", expenses: "2765", savings_rate: "29.8" },
  } as Summary;
  const cash = [2130, 2700, 3200, 2970, 3450, 3850, 4200].map((n, i) => ({
    date: iso(startOfMonth(subMonths(new Date(), 6 - i))),
    income: String(n),
    expenses: String([1650, 1850, 2050, 2200, 2470, 2765, 2860][i]),
  }));
  const cats = [
    ["Food & dining", "800", "#3989f6"],
    ["Transport", "610", "#76bbff"],
    ["Housing", "540", "#a78bfa"],
    ["Shopping", "510", "#f5b746"],
    ["Other", "400", "#4ac6aa"],
  ].map(([name, amount, color]) => ({ name: tr(name), amount, color }));
  const goals = [
      {
        name: "Japan trip",
        allocated: "1200",
        target_amount: "2000",
        currency: "USD",
      },
      {
        name: "Emergency fund",
        allocated: "2500",
        target_amount: "5000",
        currency: "USD",
      },
    ],
    recent = [
      {
        title: "Salary",
        type: "INCOME",
        amount: "3500",
        wallet_name: "Main bank",
      },
      {
        title: "Groceries",
        type: "EXPENSE",
        amount: "56.80",
        wallet_name: "Cash",
      },
    ].map((r) => ({ ...r, transaction_date: month.from, currency: "USD" }));
  return (
    <div className="demo-shell">
      <div className="demo-top">
        <Link to="/" className="brand">
          <img src="/brand/icon.svg" alt="" />
          {tr("Finora.")}
        </Link>
        <LanguagePicker />
        <Link className="secondary" to="/">
          {tr("Exit demo")}
        </Link>
      </div>
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("DEMO WORKSPACE")}</p>
          <h1>{tr("Dashboard")}</h1>
          <p>{tr("Explore Finora with sample records.")}</p>
        </div>
      </div>
      <DashboardCards
        summary={summary}
        currency={summary.currency as Currency}
        cash={cash}
        categories={cats}
        goals={goals}
        recent={recent}
        demo
        onDrill={(p) => setDetail(label(p.split("?")[0].slice(1)))}
      />
      {detail && (
        <div className="demo-detail" role="status">
          <ReceiptText size={18} />
          {detail} {tr("management is available in your personal workspace.")}
          <Link to="/">{tr("Sign in")}</Link>
          <button onClick={() => setDetail("")}>{tr("Close")}</button>
        </div>
      )}
    </div>
  );
}
