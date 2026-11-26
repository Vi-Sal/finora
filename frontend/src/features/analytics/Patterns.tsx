import { useState } from "react";
import { Link } from "react-router-dom";
import { useData } from "../../services/api";
import { useUI } from "../../stores/ui";
import { Card, Busy, Empty, ErrorBox } from "../../components/glass/System";
import { FinanceChart } from "../../components/charts/FinanceChart";
import type { Datum } from "../../types";
import { money, shortDate } from "../../utils/format";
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
            <h2>Monthly closing balance</h2>
            <FinanceChart
              data={d.monthly_balance}
              kind="balance"
              currency={currency}
            />
          </Card>
          <Card>
            <h2>Wallet allocation</h2>
            <FinanceChart
              kind="donut"
              data={d.wallets}
              currency={currency}
              onCategory={setPicked}
            />
            {picked && (
              <Link to={"/transactions?wallet=" + picked}>
                View wallet transactions
              </Link>
            )}
          </Card>
        </div>
      )}
      {["Expenses", "Overview"].includes(tab) && (
        <div className="dashboard-pair">
          <Card>
            <h2>Largest expenses</h2>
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
              <Empty title="No expenses in this period" />
            )}
          </Card>
          <Card>
            <h2>Spending by weekday</h2>
            <dl>
              {d.weekdays.map((r) => (
                <div key={String(r.weekday)}>
                  <dt>
                    {
                      [
                        "Monday",
                        "Tuesday",
                        "Wednesday",
                        "Thursday",
                        "Friday",
                        "Saturday",
                        "Sunday",
                      ][Number(r.weekday) - 1]
                    }
                  </dt>
                  <dd>{money(r.amount, currency, hide)}</dd>
                </div>
              ))}
              <div>
                <dt>Average per calendar day</dt>
                <dd>{money(d.daily_average, currency, hide)}</dd>
              </div>
            </dl>
          </Card>
        </div>
      )}
      {tab === "Trends" && (
        <Card>
          <h2>Same period last year</h2>
          <dl>
            {["income", "expenses", "net"].map((k) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{money(d.prior_year[k], currency, hide)}</dd>
              </div>
            ))}
          </dl>
        </Card>
      )}
      {["Expenses", "Trends"].includes(tab) && (
        <Card>
          <h2>Daily spending</h2>
          {hide ? (
            <p>Hidden in privacy mode</p>
          ) : (
            <div className="heatmap">
              {d.daily
                .filter((r) => Number(r.expenses) > 0)
                .map((r) => (
                  <Link
                    key={String(r.date)}
                    title={
                      shortDate(r.date) + " · " + money(r.expenses, currency)
                    }
                    style={{
                      opacity: Math.max(
                        0.45,
                        Number(r.expenses) /
                          Math.max(
                            ...d.daily.map((x) => Number(x.expenses)),
                            1,
                          ),
                      ),
                    }}
                    to={"/transactions?from=" + r.date + "&to=" + r.date}
                  >
                    {String(r.date).slice(5)}
                  </Link>
                ))}
            </div>
          )}
        </Card>
      )}
    </>
  );
}
