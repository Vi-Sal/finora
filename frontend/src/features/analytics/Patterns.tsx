import { tr } from "../../i18n/core";
import { useState } from "react";
import { Link } from "react-router-dom";
import { useData } from "../../services/api";
import { useUI } from "../../stores/ui";
import { Card, Busy, Empty, ErrorBox } from "../../components/glass/System";
import { FinanceChart } from "../../components/charts/FinanceChart";
import type { Datum } from "../../types";
import { dayAfter, money, shortDate } from "../../utils/format";
type Data = {
  wallets: Datum[];
  largest: Datum[];
  weekdays: Datum[];
  daily: Datum[];
  prior_year: Datum;
  daily_average: string | null;
  monthly_balance: Datum[];
};
export function Patterns({
  q,
  currency,
  tab,
}: {
  q: string;
  currency: string;
  tab: string;
}) {
  const data = useData<Data>("/analytics/patterns" + q),
    hide = useUI((s) => s.privacy),
    [picked, setPicked] = useState("");
  if (data.error) return <ErrorBox error={data.error} />;
  if (!data.data) return <Busy />;
  const d = data.data;
  return (
    <>
      {["Overview", "Trends"].includes(tab) && (
        <div className="dashboard-pair">
          <Card>
            <h2>{tr("Monthly closing balance")}</h2>
            <FinanceChart
              data={d.monthly_balance}
              kind="balance"
              currency={currency}
            />
          </Card>
          <Card>
            <h2>{tr("Wallet allocation")}</h2>
            <FinanceChart
              kind="donut"
              data={d.wallets}
              currency={currency}
              onCategory={setPicked}
            />
            {picked && (
              <Link to={"/transactions?wallet=" + picked}>
                {tr("View wallet transactions")}
              </Link>
            )}
          </Card>
        </div>
      )}
      {["Expenses", "Overview"].includes(tab) && (
        <div className="dashboard-pair">
          <Card>
            <h2>{tr("Largest expenses")}</h2>
            {d.largest.length ? (
              d.largest.map((r) => (
                <Link
                  className="item-link"
                  to={"/transactions?id=" + r.id}
                  key={String(r.id)}
                >
                  {r.title}
                  <b>{money(r.amount, r.currency, hide)}</b>
                </Link>
              ))
            ) : (
              <Empty title={tr("No expenses in this period")} />
            )}
          </Card>
          <Card>
            <h2>{tr("Spending by weekday")}</h2>
            <dl>
              {d.weekdays.map((r) => (
                <div key={String(r.weekday)}>
                  <dt>
                    {
                      [
                        tr("Monday"),
                        tr("Tuesday"),
                        tr("Wednesday"),
                        tr("Thursday"),
                        tr("Friday"),
                        tr("Saturday"),
                        tr("Sunday"),
                      ][Number(r.weekday) - 1]
                    }
                  </dt>
                  <dd>{money(r.amount, currency, hide)}</dd>
                </div>
              ))}
              <div>
                <dt>{tr("Average per calendar day")}</dt>
                <dd>{money(d.daily_average, currency, hide)}</dd>
              </div>
            </dl>
          </Card>
        </div>
      )}
      {tab === "Trends" && (
        <Card>
          <h2>{tr("Same period last year")}</h2>
          <dl>
            {["income", "expenses", "net"].map((k) => (
              <div key={k}>
                <dt>{tr(k)}</dt>
                <dd>{money(d.prior_year[k], currency, hide)}</dd>
              </div>
            ))}
          </dl>
        </Card>
      )}
      {["Expenses", "Trends"].includes(tab) && (
        <Card>
          <h2>{tr("Daily spending")}</h2>
          {hide ? (
            <p>{tr("Hidden in privacy mode")}</p>
          ) : (
            <SpendingHeatmap q={q} daily={d.daily} currency={currency} />
          )}
        </Card>
      )}
    </>
  );
}

/** Calendar heatmap: one cell per day, columns are weeks (Monday first). */
function SpendingHeatmap({
  q,
  daily,
  currency,
}: {
  q: string;
  daily: Datum[];
  currency: string;
}) {
  const params = new URLSearchParams(q.replace(/^\?/, ""));
  const byDay = new Map(
    daily.map((r) => [String(r.date).slice(0, 10), Number(r.expenses) || 0]),
  );
  const days = [...byDay.keys()].sort();
  const from = params.get("from") || days[0],
    to = params.get("to") || days[days.length - 1];
  if (!from || !to) return <Empty title={tr("No spending in this period")} />;
  const cells: string[] = [];
  for (let d = from; d <= to && cells.length < 400; d = dayAfter(d, 1))
    cells.push(d);
  const max = Math.max(...byDay.values(), 0);
  const level = (v: number) =>
    v <= 0 || max <= 0 ? 0 : Math.min(4, Math.ceil((v / max) * 4));
  const offset = (new Date(from + "T12:00:00").getDay() + 6) % 7;
  return (
    <>
      <div
        className="calendar-heatmap"
        role="img"
        aria-label={tr("Daily spending heatmap")}
      >
        {Array.from({ length: offset }, (_, i) => (
          <span key={"pad" + i} className="pad" />
        ))}
        {cells.map((day) => {
          const v = byDay.get(day) || 0;
          return v > 0 ? (
            <Link
              key={day}
              className={"lvl" + level(v)}
              title={shortDate(day) + " · " + money(String(v), currency)}
              aria-label={shortDate(day) + " " + money(String(v), currency)}
              to={"/transactions?type=EXPENSE&from=" + day + "&to=" + day}
            />
          ) : (
            <span key={day} className="lvl0" title={shortDate(day)} />
          );
        })}
      </div>
      <div className="heatmap-legend">
        {tr("Less")}
        {[0, 1, 2, 3, 4].map((l) => (
          <span key={l} className={"lvl" + l} />
        ))}
        {tr("More")}
      </div>
    </>
  );
}
