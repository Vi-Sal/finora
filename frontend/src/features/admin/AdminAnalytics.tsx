import { tr } from "../../i18n/core";
import { useState } from "react";
import { Link } from "react-router-dom";
import { Card, ErrorBox, GlassSkeleton, Empty } from "../../components/glass/System";
import { useData } from "../../services/api";
import { money } from "../../utils/format";
import type { Datum } from "../../types";
import { SeriesChart } from "./charts";
import { count, period, PeriodPicker, qs, ReadOnly, StatusPill, when } from "./common";

type Cached<T> = { data: T; last_updated: string };
const METRICS: [string, string][] = [
  ["balance", "Highest recorded balance"],
  ["income", "Highest recorded income"],
  ["expenses", "Highest recorded expenses"],
  ["savings", "Highest savings allocations"],
  ["net", "Highest recorded net cash flow"],
  ["transactions", "Most transactions"],
];

export default function AdminAnalytics() {
  const [p, setP] = useState(period("month")),
    [currency, setCurrency] = useState("USD"),
    [metric, setMetric] = useState("balance"),
    [limit, setLimit] = useState(10),
    [group, setGroup] = useState("day"),
    [includeDeleted, setIncludeDeleted] = useState(false);
  const status = includeDeleted ? "ACTIVE,SUSPENDED,DELETED" : "ACTIVE,SUSPENDED";
  const base = { from: p.from, to: p.to, status };
  const overview = useData<Cached<{ currencies: Datum[]; note: string }>>("/admin/analytics/overview" + qs(base)),
    ranking = useData<{ items: Datum[]; label: string; period_applies: boolean }>("/admin/analytics/rankings" + qs({ ...base, metric, currency, limit })),
    trend = useData<Cached<Datum[]>>("/admin/analytics/income-expenses" + qs({ ...base, currency, group })),
    categories = useData<Cached<Datum[]>>("/admin/analytics/categories" + qs({ ...base, currency })),
    currencies = useData<Cached<Datum[]>>("/admin/analytics/currencies" + qs({ status })),
    adoption = useData<Cached<Datum>>("/admin/analytics/feature-adoption" + qs({ status })),
    growth = useData<Cached<Record<string, Datum[]>>>("/admin/analytics/user-growth" + qs({ from: p.from, to: p.to }));
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("MANAGEMENT")}</p>
          <h1>
            {tr("Financial Analytics")} <ReadOnly />
          </h1>
          <p>{tr("User-recorded values, per currency. USD and KHR are never added together. Rankings are audited.")}</p>
        </div>
        <div className="actions">
          <PeriodPicker value={p} onChange={setP} />
          <select aria-label={tr("Currency")} value={currency} onChange={(e) => setCurrency(e.target.value)}>
            <option>USD</option>
            <option>KHR</option>
          </select>
          <label className="check">
            <input type="checkbox" checked={includeDeleted} onChange={(e) => setIncludeDeleted(e.target.checked)} /> {tr("Include deleted accounts")}
          </label>
        </div>
      </div>
      {overview.error && <ErrorBox error={overview.error} retry={() => overview.refetch()} />}
      <div className="admin-currency-grid">
        {!overview.data
          ? [0, 1].map((i) => <Card key={i}><GlassSkeleton /></Card>)
          : overview.data.data.currencies.map((c) => (
              <Card key={String(c.currency)}>
                <h3>{c.currency}</h3>
                <dl className="admin-dl">
                  <div><dt>{tr("Current recorded balances")}</dt><dd>{money(c.balance, c.currency)}</dd></div>
                  <div><dt>{tr("Income")}</dt><dd>{money(c.income, c.currency)}</dd></div>
                  <div><dt>{tr("Expenses")}</dt><dd>{money(c.expenses, c.currency)}</dd></div>
                  <div><dt>{tr("Net cash flow")}</dt><dd>{money(c.net, c.currency)}</dd></div>
                  <div><dt>{tr("Savings allocations")}</dt><dd>{money(c.savings, c.currency)}</dd></div>
                  <div><dt>{tr("Transactions")}</dt><dd>{count(c.transactions)}</dd></div>
                </dl>
              </Card>
            ))}
      </div>
      {overview.data && <p className="admin-note">{tr("Last updated")} {when(overview.data.last_updated)}.</p>}
      <Card>
        <div className="card-head">
          <h2>{tr("User rankings")}</h2>
          <div className="admin-filters">
            <select aria-label={tr("Ranking metric")} value={metric} onChange={(e) => setMetric(e.target.value)}>
              {METRICS.map(([k, l]) => <option key={k} value={k}>{tr(l)}</option>)}
            </select>
            <select aria-label={tr("Ranking size")} value={limit} onChange={(e) => setLimit(Number(e.target.value))}>
              {[5, 10, 20, 50].map((n) => <option key={n} value={n}>{tr("Top")} {n}</option>)}
            </select>
          </div>
        </div>
        {ranking.isLoading ? <GlassSkeleton /> : ranking.error ? <ErrorBox error={ranking.error} /> : !ranking.data?.items.length ? (
          <Empty title={tr("No recorded data")}>{tr("Nothing to rank for this period and currency.")}</Empty>
        ) : (
          <div className="table-scroll">
            <table className="admin-table">
              <thead>
                <tr><th>{tr("Rank")}</th><th>{tr("User")}</th><th>{tr("Username")}</th><th>{tr("Status")}</th><th>{tr(ranking.data.label)}</th><th>{tr("Currency")}</th><th>{tr("Transactions")}</th><th>{tr("Period")}</th><th aria-label={tr("View")} /></tr>
              </thead>
              <tbody>
                {ranking.data.items.map((r) => (
                  <tr key={String(r.user_id)}>
                    <td>#{r.rank}</td>
                    <td>{r.full_name}</td>
                    <td>{r.username}</td>
                    <td><StatusPill status={String(r.status)} /></td>
                    <td>{metric === "transactions" ? count(r.value) : money(r.value, currency)}</td>
                    <td>{r.currency || "—"}</td>
                    <td>{count(r.transaction_count)}</td>
                    <td>{ranking.data!.period_applies ? `${p.from} → ${p.to}` : tr("Current")}</td>
                    <td><Link to={`/admin/users/${r.user_id}`}>{tr("View summary")}</Link></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
      <div className="dashboard-pair">
        <Card>
          <div className="card-head">
            <h2>{tr("Income vs expenses (")}{currency})</h2>
            <select aria-label={tr("Group by")} value={group} onChange={(e) => setGroup(e.target.value)}>
              <option value="day">{tr("Daily")}</option>
              <option value="week">{tr("Weekly")}</option>
              <option value="month">{tr("Monthly")}</option>
            </select>
          </div>
          {trend.isLoading ? <GlassSkeleton /> : (
            <SeriesChart data={trend.data?.data} x="period" series={[{ key: "income", label: "Income" }, { key: "expenses", label: "Expenses" }, { key: "net", label: "Net" }]} />
          )}
        </Card>
        <Card>
          <h2>{tr("Expenses by category (")}{currency})</h2>
          {categories.isLoading ? <GlassSkeleton /> : (
            <SeriesChart kind="bar" data={categories.data?.data} x="name" series={[{ key: "amount", label: "Expenses" }]} />
          )}
        </Card>
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>{tr("Transaction activity")}</h2>
          {trend.isLoading ? <GlassSkeleton /> : <SeriesChart kind="bar" data={trend.data?.data} x="period" series={[{ key: "transactions", label: "Transactions" }]} />}
        </Card>
        <Card>
          <h2>{tr("Currency distribution")}</h2>
          {currencies.isLoading ? <GlassSkeleton /> : (
            <dl className="admin-dl">
              {(currencies.data?.data || []).map((c) => (
                <div key={String(c.currency)}>
                  <dt>{c.currency}</dt>
                  <dd>{count(c.users)} {tr("users ·")} {count(c.wallets)} {tr("wallets ·")} {money(c.balance, c.currency)}</dd>
                </div>
              ))}
            </dl>
          )}
        </Card>
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>{tr("Feature adoption")}</h2>
          {adoption.isLoading ? <GlassSkeleton /> : (
            <dl className="admin-dl">
              {Object.entries(adoption.data?.data || {}).map(([k, v]) => (
                <div key={k}><dt>{tr(k.replace(/_/g, " "))}</dt><dd>{count(v)}</dd></div>
              ))}
            </dl>
          )}
        </Card>
        <Card>
          <h2>{tr("User growth")}</h2>
          {growth.isLoading ? <GlassSkeleton /> : <SeriesChart kind="bar" data={growth.data?.data.registrations} x="day" series={[{ key: "users", label: "Registrations" }]} />}
        </Card>
      </div>
    </div>
  );
}
