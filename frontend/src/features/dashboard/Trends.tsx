import { tr } from "../../i18n/core";
import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { Card, Busy, ErrorBox } from "../../components/glass/System";
import { FinanceChart } from "../../components/charts/FinanceChart";
import { useData } from "../../services/api";
import type { Datum } from "../../types";
export function Trends({
  query,
  currency,
}: {
  query: string;
  currency: string;
}) {
  const [tab, setTab] = useState("Daily balance"),
    go = useNavigate();
  const path =
    tab === "Monthly cash flow"
      ? "/dashboard/cash-flow"
      : tab === "Wallet allocation"
        ? "/dashboard/wallet-allocation"
        : "/dashboard/balance-trend";
  const data = useData<Datum[]>(path + query),
    rows = data.data || [],
    monthly = new Map<string, Datum>();
  if (tab === "Monthly balance")
    rows.forEach((row) => monthly.set(String(row.date).slice(0, 7), row));
  return (
    <Card>
      <div className="card-head">
        <h2>{tr("Financial trends")}</h2>
      </div>
      <div className="segments slim">
        {[
          "Daily balance",
          "Monthly balance",
          "Monthly cash flow",
          "Wallet allocation",
        ].map((t) => (
          <button
            key={t}
            className={tab === t ? "selected" : ""}
            onClick={() => setTab(t)}
          >
            {tr(t)}
          </button>
        ))}
      </div>
      {data.error ? (
        <ErrorBox error={data.error} />
      ) : data.isLoading ? (
        <Busy />
      ) : (
        <FinanceChart
          data={tab === "Monthly balance" ? [...monthly.values()] : rows}
          kind={
            tab === "Monthly cash flow"
              ? "cash"
              : tab === "Wallet allocation"
                ? "donut"
                : "balance"
          }
          currency={currency}
          onCategory={(id) => go("/transactions?wallet=" + id)}
        />
      )}
    </Card>
  );
}
