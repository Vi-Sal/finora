import { tr } from "../../i18n/core";
import { Patterns } from "./Patterns";
import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { Download } from "lucide-react";
import { useData, params } from "../../services/api";
import { useWorkspace } from "../../app/context";
import { useUI } from "../../stores/ui";
import { Card, Busy, ErrorBox } from "../../components/glass/System";
import { FinanceChart } from "../../components/charts/FinanceChart";
import { PeriodFilter } from "../dashboard/Overview";
import { range, money } from "../../utils/format";
import type { Datum, Summary } from "../../types";
export default function Analytics() {
  const { prefs } = useWorkspace(),
    go = useNavigate(),
    hide = useUI((s) => s.privacy),
    [tab, setTab] = useState("Overview"),
    [period, setPeriod] = useState(
      new URLSearchParams(location.search).get("period") || "Last 6 months",
    ),
    [dates, setDates] = useState(
      range(period, prefs.timezone, prefs.cycle_start, prefs.week_start),
    ),
    q = params(dates),
    s = useData<Summary>("/analytics/overview" + q),
    cash = useData<Datum[]>("/analytics/income" + q),
    cats = useData<Datum[]>("/analytics/categories" + q),
    trend = useData<Datum[]>("/analytics/trends" + q);
  const error = [s, cash, cats, trend].find((x) => x.error);
  return (
    <>
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("REPORTING")}</p>
          <h1>{tr("Analytics")}</h1>
          <p>{tr("Explore the patterns in your finances.")}</p>
        </div>
        <div className="actions">
          <PeriodFilter
            {...dates}
            period={period}
            setPeriod={(v) => {
              setPeriod(v);
              if (v !== "Custom")
                setDates(
                  range(v, prefs.timezone, prefs.cycle_start, prefs.week_start),
                );
            }}
            setDates={(from, to) => setDates({ from, to })}
          />
          <a className="secondary" href={"/api/v1/analytics/export" + q}>
            <Download size={16} /> CSV
          </a>
        </div>
      </div>
      <div className="segments slim">
        {[
          "Overview",
          "Income",
          "Expenses",
          "Categories",
          "Savings",
          "Trends",
        ].map((t) => (
          <button
            className={tab === t ? "selected" : ""}
            key={t}
            onClick={() => setTab(t)}
          >
            {tr(t)}
          </button>
        ))}
      </div>
      {error ? (
        <ErrorBox error={error.error} />
      ) : !s.data || !cash.data || !cats.data || !trend.data ? (
        <Busy />
      ) : (
        <>
          {(tab === "Overview" || tab === "Savings") && (
            <div className="resource-grid">
              {(tab === "Savings"
                ? [
                    ["Contributions", "savings"],
                    ["Unallocated balance", "available"],
                    ["Reserved funds", "reserved"],
                  ]
                : [
                    ["Income", "income"],
                    ["Expenses", "expenses"],
                    ["Net cash flow", "net"],
                  ]
              ).map(([n, k]) => (
                <Card key={k}>
                  <small>{tr(n)}</small>
                  <h3>
                    {money(s.data![k as keyof Summary], prefs.currency, hide)}
                  </h3>
                </Card>
              ))}
            </div>
          )}
          {["Overview", "Income", "Expenses"].includes(tab) && (
            <Card>
              <h2>
                {tab === "Overview" ? tr("Income and expenses") : tab + " trend"}
              </h2>
              <FinanceChart
                data={cash.data.map((r) => ({
                  ...r,
                  ...(tab === "Income"
                    ? { expenses: 0 }
                    : tab === "Expenses"
                      ? { income: 0 }
                      : {}),
                }))}
                currency={prefs.currency}
              />
            </Card>
          )}
          {["Overview", "Categories", "Expenses"].includes(tab) && (
            <Card>
              <h2>{tr("Expense breakdown")}</h2>
              <FinanceChart
                kind="donut"
                currency={prefs.currency}
                data={cats.data}
                onCategory={(id) => go("/transactions?category=" + id)}
              />
            </Card>
          )}
          {["Overview", "Trends"].includes(tab) && (
            <Card>
              <h2>{tr("Daily wallet balance")}</h2>
              <FinanceChart
                kind="balance"
                currency={prefs.currency}
                data={trend.data}
              />
            </Card>
          )}
          <Patterns q={q} currency={prefs.currency} tab={tab} />
        </>
      )}
    </>
  );
}
