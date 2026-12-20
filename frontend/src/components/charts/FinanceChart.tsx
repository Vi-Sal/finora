import { categoryName, tr } from "../../i18n/core";
import { useState } from "react";
import {
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  ResponsiveContainer,
  PieChart,
  Pie,
  Cell,
  AreaChart,
  Area,
} from "recharts";
import { EyeOff } from "lucide-react";
import type { Datum } from "../../types";
import { money, shortDate } from "../../utils/format";
import { Empty } from "../glass/System";
import { useUI } from "../../stores/ui";
export function FinanceChart({
  data,
  kind = "cash",
  currency,
  onCategory,
}: {
  data: Datum[];
  kind?: "cash" | "donut" | "balance";
  currency: string;
  onCategory?: (v: string) => void;
}) {
  const hidden = useUI((s) => s.privacy),
    [series, toggle] = useState({ income: true, expenses: true });
  if (hidden)
    return (
      <div className="chart-hidden">
        <EyeOff size={22} />
        <span>{tr("Chart hidden in privacy mode")}</span>
      </div>
    );
  const keys =
    kind === "cash"
      ? ["income", "expenses"]
      : kind === "balance"
        ? ["balance"]
        : ["amount"];
  if (data.some((r) => keys.some((k) => r[k] === null)))
    return (
      <Empty title={tr("Conversion unavailable")}>
        {tr("A required exchange rate is missing.")}
      </Empty>
    );
  if (!data.length || data.every((r) => keys.every((k) => Number(r[k]) === 0)))
    return (
      <Empty title={tr("No activity in this period")}>
        {tr("Your recorded movements will appear here.")}
      </Empty>
    );
  const values: Datum[] = data.map((r) => ({
    ...r,
    name: categoryName(String(r.name ?? ""), r.builtin_category),
    ...Object.fromEntries(keys.map((k) => [k, Number(r[k])])),
  }));
  const tip = (v: unknown) => money(v, currency);
  const axis = { fontSize: 11, fill: "var(--muted)" };
  if (kind === "donut")
    return (
      <div className="donut-wrap">
        <div role="img" aria-label={tr("Spending by category")} className="donut">
          <ResponsiveContainer width="100%" height="100%">
            <PieChart>
              <Pie
                data={values.filter((v) => Number(v.amount) > 0)}
                dataKey="amount"
                nameKey="name"
                innerRadius="62%"
                outerRadius="89%"
                stroke="var(--panel)"
                strokeWidth={3}
                onClick={(v) =>
                  onCategory?.(String(v.payload?.category_id ?? ""))
                }
              >
                {values
                  .filter((v) => Number(v.amount) > 0)
                  .map((r, i) => (
                    <Cell key={i} fill={String(r.color || "#4285ed")} />
                  ))}
              </Pie>
              <Tooltip formatter={tip} />
            </PieChart>
          </ResponsiveContainer>
        </div>
        <div className="legend-list">
          {data.map((r, i) => (
            <button
              key={i}
              onClick={() => onCategory?.(String(r.category_id ?? ""))}
            >
              <i style={{ background: String(r.color) }} />
              {categoryName(String(r.name), r.builtin_category)}
              <b>{money(r.amount, currency)}</b>
            </button>
          ))}
        </div>
      </div>
    );
  return (
    <div>
      {kind === "cash" && (
        <div className="chart-legend">
          {(["income", "expenses"] as const).map((k) => (
            <button
              key={k}
              aria-pressed={series[k]}
              onClick={() => toggle({ ...series, [k]: !series[k] })}
            >
              <i className={k} />
              {k === "income" ? tr("Income") : tr("Expenses")}
            </button>
          ))}
        </div>
      )}
      <div
        role="img"
        aria-label={
          kind === "cash"
            ? tr("Income and expenses over time")
            : tr("Balance over time")
        }
        className="plot"
      >
        <ResponsiveContainer width="100%" height="100%">
          {kind === "cash" ? (
            <BarChart data={values} barGap={4}>
              <CartesianGrid
                strokeDasharray="3 5"
                vertical={false}
                stroke="var(--line)"
              />
              <XAxis
                dataKey="date"
                tick={axis}
                axisLine={false}
                tickLine={false}
                tickFormatter={(v) => shortDate(v).split(",")[0]}
              />
              <YAxis
                width={42}
                tick={axis}
                axisLine={false}
                tickLine={false}
                tickFormatter={(v) =>
                  Intl.NumberFormat("en", { notation: "compact" }).format(v)
                }
              />
              <Tooltip formatter={tip} cursor={{ fill: "var(--wash)" }} />
              {series.income && (
                <Bar
                  name={tr("Income")}
                  dataKey="income"
                  fill="var(--chart-income)"
                  radius={[5, 5, 0, 0]}
                  maxBarSize={26}
                />
              )}{" "}
              {series.expenses && (
                <Bar
                  name={tr("Expenses")}
                  dataKey="expenses"
                  fill="var(--chart-expense)"
                  radius={[5, 5, 0, 0]}
                  maxBarSize={26}
                />
              )}
            </BarChart>
          ) : (
            <AreaChart data={values}>
              <CartesianGrid vertical={false} stroke="var(--line)" />
              <XAxis
                dataKey="date"
                tick={axis}
                tickFormatter={(v) => shortDate(v).split(",")[0]}
              />
              <YAxis width={44} tick={axis} />
              <Tooltip formatter={tip} />
              <Area
                type="monotone"
                dataKey="balance"
                stroke="var(--chart-income)"
                fill="var(--chart-income-soft)"
                fillOpacity={0.22}
              />
            </AreaChart>
          )}
        </ResponsiveContainer>
      </div>
    </div>
  );
}
