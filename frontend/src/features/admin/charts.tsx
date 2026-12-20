import { tr } from "../../i18n/core";
import {
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { Empty } from "../../components/glass/System";

type Row = Record<string, unknown>;
/** Theme-aware series colors (see --chart-1…5 in styles/themes.css). */
const COLORS = ["var(--chart-1)", "var(--chart-2)", "var(--chart-3)", "var(--chart-4)", "var(--chart-5)"];
const num = (v: unknown) => (v == null ? 0 : Number(v));

/** Accessible line/bar chart for admin series (values arrive as decimal strings). */
export function SeriesChart({
  data,
  x,
  series,
  kind = "line",
  height = 240,
}: {
  data: Row[] | undefined;
  x: string;
  series: { key: string; label: string }[];
  kind?: "line" | "bar";
  height?: number;
}) {
  if (!data?.length) return <Empty title={tr("No data for this period")}>{tr("Nothing was recorded in the selected range.")}</Empty>;
  const rows = data.map((r) => {
    const o: Row = { [x]: String(r[x]).slice(0, 10) };
    for (const s of series) o[s.key] = num(r[s.key]);
    return o;
  });
  const Chart = kind === "bar" ? BarChart : LineChart;
  return (
    <div className="admin-chart" role="img" aria-label={series.map((s) => tr(s.label)).join(", ") + tr(" chart")}>
      <ResponsiveContainer width="100%" height={height}>
        <Chart data={rows} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
          <CartesianGrid strokeDasharray="3 3" opacity={0.25} />
          <XAxis dataKey={x} tick={{ fontSize: 11 }} minTickGap={16} />
          <YAxis tick={{ fontSize: 11 }} width={56} />
          <Tooltip />
          <Legend />
          {series.map((s, i) =>
            kind === "bar" ? (
              <Bar key={s.key} dataKey={s.key} name={tr(s.label)} fill={COLORS[i % COLORS.length]} radius={[6, 6, 0, 0]} />
            ) : (
              <Line key={s.key} dataKey={s.key} name={tr(s.label)} stroke={COLORS[i % COLORS.length]} strokeWidth={2} dot={false} />
            ),
          )}
        </Chart>
      </ResponsiveContainer>
    </div>
  );
}
