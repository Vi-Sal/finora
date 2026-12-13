import { useState } from "react";
import { Link } from "react-router-dom";
import { Card, ErrorBox, GlassSkeleton } from "../../components/glass/System";
import { useData } from "../../services/api";
import { money } from "../../utils/format";
import type { Datum } from "../../types";
import { SeriesChart } from "./charts";
import { count, day, Kpi, period, PeriodPicker, qs, ReadOnly, StatusPill, when } from "./common";
import { Avatar, userAvatarUrl } from "../../components/ui/avatar";

type Cached<T> = { data: T; last_updated: string };
type CurrencyRow = Record<string, string | number>;
type Dash = { users: Record<string, number>; finance: CurrencyRow[]; note: string };

export default function AdminDashboard() {
  const [p, setP] = useState(period("month"));
  const [currency, setCurrency] = useState("USD");
  const q = qs({ from: p.from, to: p.to });
  const dash = useData<Cached<Dash>>("/admin/dashboard" + q),
    growth = useData<Cached<Record<string, Datum[]>>>("/admin/dashboard/user-growth" + q),
    trend = useData<Cached<Datum[]>>("/admin/dashboard/financial-trends" + qs({ from: p.from, to: p.to, currency })),
    recent = useData<Record<string, unknown>>("/admin/dashboard/recent-activity"),
    top = (metric: string) => `/admin/analytics/rankings${qs({ metric, currency, limit: 5, from: p.from, to: p.to })}`,
    topBalance = useData<{ items: Datum[] }>(top("balance")),
    topIncome = useData<{ items: Datum[] }>(top("income")),
    topExpenses = useData<{ items: Datum[] }>(top("expenses"));
  const u = dash.data?.data.users;
  const registrations = growth.data?.data.registrations;
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">ADMIN CONSOLE</p>
          <h1>Platform overview</h1>
          <p>
            Live data from Finora's database. Last updated {dash.data ? when(dash.data.last_updated) : "…"}.
          </p>
        </div>
        <div className="actions">
          <PeriodPicker value={p} onChange={setP} />
          <select aria-label="Currency" value={currency} onChange={(e) => setCurrency(e.target.value)}>
            <option>USD</option>
            <option>KHR</option>
          </select>
        </div>
      </div>
      {dash.error && <ErrorBox error={dash.error} retry={() => dash.refetch()} />}
      <h2 className="admin-section">Users</h2>
      <div className="admin-kpis">
        {!u ? (
          [0, 1, 2, 3, 4, 5].map((i) => <div className="card admin-kpi" key={i}><GlassSkeleton /></div>)
        ) : (
          <>
            <Kpi label="Registered users" value={count(u.total)} hint={`${count(u.new_month)} new this month · ${count(u.new_today)} today`} />
            <Kpi label="Active accounts" value={count(u.active)} hint={`${count(u.suspended)} suspended · ${count(u.deleted)} deleted`} />
            <Kpi label="Recently active" value={count(u.active_7d)} hint={`last 7 days · ${count(u.active_30d)} in 30 days`} />
            <Kpi label="New this week" value={count(u.new_week)} hint="registrations in the last 7 days" />
            <Kpi label="Telegram connected" value={count(u.telegram_connected)} hint={`${u.telegram_percentage}% of users`} />
            <Kpi label="Optional phone shared" value={count(u.with_phone)} hint="shared through Telegram" />
          </>
        )}
      </div>
      <h2 className="admin-section">
        Recorded finances <ReadOnly />
      </h2>
      <p className="admin-note">{dash.data?.data.note}</p>
      <div className="admin-currency-grid">
        {!dash.data
          ? [0, 1].map((i) => <Card key={i}><GlassSkeleton /></Card>)
          : dash.data.data.finance.map((c) => (
              <Card key={String(c.currency)}>
                <h3>{c.currency}</h3>
                <dl className="admin-dl">
                  <div><dt>Current recorded balances</dt><dd>{money(c.balance, c.currency)}</dd></div>
                  <div><dt>Income (period)</dt><dd>{money(c.income, c.currency)}</dd></div>
                  <div><dt>Expenses (period)</dt><dd>{money(c.expenses, c.currency)}</dd></div>
                  <div><dt>Net cash flow</dt><dd>{money(c.net, c.currency)}</dd></div>
                  <div><dt>Savings allocations</dt><dd>{money(c.savings, c.currency)}</dd></div>
                  <div><dt>Wallets</dt><dd>{count(c.wallets)}</dd></div>
                  <div><dt>Transactions</dt><dd>{count(c.transactions)}</dd></div>
                  <div><dt>Average transaction</dt><dd>{money(c.average_transaction, c.currency)}</dd></div>
                  <div><dt>Users recording activity</dt><dd>{count(c.users_with_activity)}</dd></div>
                </dl>
              </Card>
            ))}
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>Income vs expenses ({currency})</h2>
          {trend.isLoading ? <GlassSkeleton /> : (
            <SeriesChart data={trend.data?.data} x="period" series={[{ key: "income", label: "Income" }, { key: "expenses", label: "Expenses" }]} />
          )}
        </Card>
        <Card>
          <h2>Registrations and activity</h2>
          {growth.isLoading ? <GlassSkeleton /> : (
            <SeriesChart
              kind="bar"
              data={mergeDays(registrations, growth.data?.data.active_users)}
              x="day"
              series={[{ key: "users", label: "New users" }, { key: "active", label: "Active users" }]}
            />
          )}
        </Card>
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>Transaction activity</h2>
          {growth.isLoading ? <GlassSkeleton /> : (
            <SeriesChart data={growth.data?.data.transactions} x="day" series={[{ key: "transactions", label: "Transactions" }]} />
          )}
        </Card>
        <Card>
          <h2>Telegram adoption</h2>
          {growth.isLoading ? <GlassSkeleton /> : (
            <SeriesChart kind="bar" data={growth.data?.data.telegram_links} x="day" series={[{ key: "linked", label: "Telegram links" }]} />
          )}
        </Card>
      </div>
      <h2 className="admin-section">
        Top users ({currency}) <ReadOnly />
      </h2>
      <div className="admin-three">
        <TopList title="Highest recorded balance" q={topBalance} currency={currency} />
        <TopList title="Highest recorded income" q={topIncome} currency={currency} />
        <TopList title="Highest recorded expenses" q={topExpenses} currency={currency} />
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>Recent registrations</h2>
          {recent.isLoading ? <GlassSkeleton /> : (
            <ul className="admin-list">
              {((recent.data?.registrations as Datum[]) || []).map((r) => (
                <li key={String(r.id)}>
                  <Avatar name={r.full_name} src={userAvatarUrl(r.id, r.avatar_version)} />
                  <Link className="admin-list-main" to={`/admin/users/${r.id}`}>
                    <strong>{r.full_name}</strong>
                    <small>{r.username} · {day(r.created_at)}</small>
                  </Link>
                  <StatusPill status={String(r.status)} />
                </li>
              ))}
            </ul>
          )}
        </Card>
        <Card>
          <h2>Recent administrative activity</h2>
          {recent.isLoading ? <GlassSkeleton /> : (
            <ul className="admin-list">
              {((recent.data?.admin_activity as Datum[]) || []).map((r) => (
                <li key={String(r.id)}>
                  <span className="admin-list-main">
                    <strong>{label(r.action)}</strong>
                    <small>{r.target_username ? r.target_username + " · " : ""}{when(r.created_at)}</small>
                  </span>
                  <StatusPill status={String(r.result)} />
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>Telegram integration</h2>
          <Facts data={recent.data?.telegram as Datum} />
        </Card>
        <Card>
          <h2>System health</h2>
          <Facts data={recent.data?.system as Datum} />
        </Card>
      </div>
    </div>
  );
}

const label = (s: unknown) => String(s || "").toLowerCase().replace(/_/g, " ").replace(/^\w/, (c) => c.toUpperCase());

function mergeDays(a?: Datum[], b?: Datum[]) {
  const map = new Map<string, Datum>();
  for (const r of a || []) map.set(String(r.day), { day: r.day, users: r.users, active: 0 });
  for (const r of b || []) map.set(String(r.day), { ...(map.get(String(r.day)) || { day: r.day, users: 0 }), active: r.users });
  return [...map.values()].sort((x, y) => String(x.day).localeCompare(String(y.day)));
}

function TopList({ title, q, currency }: { title: string; q: { data?: { items: Datum[] }; isLoading: boolean }; currency: string }) {
  return (
    <Card>
      <h3>{title}</h3>
      {q.isLoading ? <GlassSkeleton /> : (
        <ol className="admin-rank">
          {(q.data?.items || []).map((r) => (
            <li key={String(r.user_id)}>
              <Link to={`/admin/users/${r.user_id}`}>{r.full_name}</Link>
              <span>{money(r.value, currency)}</span>
            </li>
          ))}
          {!q.data?.items?.length && <li className="muted-note">No recorded data yet.</li>}
        </ol>
      )}
    </Card>
  );
}

export function Facts({ data }: { data?: Datum }) {
  if (!data) return <GlassSkeleton />;
  return (
    <dl className="admin-dl">
      {Object.entries(data).map(([k, v]) => (
        <div key={k}>
          <dt>{label(k)}</dt>
          <dd>{v == null ? "—" : String(v).match(/^\d{4}-\d{2}-\d{2}T/) ? when(v) : String(v)}</dd>
        </div>
      ))}
    </dl>
  );
}
