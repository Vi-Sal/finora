import { km } from "date-fns/locale/km";
import { tr, locale } from "../i18n/core";
import {
  addDays,
  endOfMonth,
  endOfWeek,
  endOfYear,
  format,
  startOfMonth,
  startOfWeek,
  startOfYear,
  subMonths,
} from "date-fns";
export const iso = (d: Date) => format(d, "yyyy-MM-dd");
export function localToday(zone = "Asia/Phnom_Penh") {
  const fields = new Intl.DateTimeFormat("en-CA", {
    timeZone: zone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(new Date());
  return ["year", "month", "day"]
    .map((k) => fields.find((p) => p.type === k)?.value)
    .join("-");
}
export function range(
  kind: string,
  zone?: string,
  cycleStart = 1,
  weekStart = 1,
) {
  let d = new Date(localToday(zone) + "T12:00:00"),
    a = startOfMonth(d),
    b = endOfMonth(d);
  const anchor = new Date(d.getFullYear(), d.getMonth(), cycleStart);
  const cycle = anchor > d ? subMonths(anchor, 1) : anchor;
  const weekStartsOn = (weekStart % 7) as 0 | 1 | 2 | 3 | 4 | 5 | 6;
  switch (kind) {
    case "This month":
      a = cycle;
      b = addDays(
        new Date(cycle.getFullYear(), cycle.getMonth() + 1, cycleStart),
        -1,
      );
      break;
    case "This week":
      a = startOfWeek(d, { weekStartsOn });
      b = endOfWeek(d, { weekStartsOn });
      break;
    case "Last month":
      a = subMonths(cycle, 1);
      b = addDays(cycle, -1);
      break;
    case "Last 3 months":
      a = startOfMonth(subMonths(d, 2));
      break;
    case "Last 6 months":
      a = startOfMonth(subMonths(d, 5));
      break;
    case "This year":
      a = startOfYear(d);
      b = endOfYear(d);
      break;
  }
  return { from: iso(a), to: iso(b) };
}
export function money(
  value: unknown,
  currency: unknown = "USD",
  hidden = false,
) {
  if (hidden) return "••••";
  if (value == null) return tr("Unavailable");
  const s = String(value);
  const places = currency === "KHR" ? 0 : 2;
  const neg = s.startsWith("-");
  const [whole, frac = ""] = s.replace(/^[-+]/, "").split(".");
  if (!/^\d+$/.test(whole)) return tr("Unavailable");
  let units = BigInt(whole + frac.padEnd(places, "0").slice(0, places));
  if (Number(frac[places] || 0) >= 5) units++;
  const scale = 10n ** BigInt(places);
  return (
    (neg && units !== 0n ? "−" : "") +
    (currency === "KHR" ? "៛" : "$") +
    (units / scale).toLocaleString("en-US") +
    (places ? "." + String(units % scale).padStart(places, "0") : "")
  );
}
export const label = (s: unknown) =>
  tr(String(s ?? "")
    .toLowerCase()
    .replaceAll("_", " ")
    .replace(/^./, (c) => c.toUpperCase()));
export function displayDate(date: Date, pattern: string) {
  return format(date, pattern, locale() === "km-KH" ? {locale: km} : {});
}
export function shortDate(value: unknown) {
  if (!value) return "—";
  const date = new Date(String(value).slice(0, 10) + "T12:00:00");
  return displayDate(date, locale() === "km-KH" ? "d MMMM yyyy" : "MMM d, yyyy");
}
export const dayAfter = (date: string, n: number) =>
  iso(addDays(new Date(date + "T12:00:00"), n));

/** Exact decimal subtraction for display, avoiding binary floating point. */
export function subtractDecimal(a: string, b: string): string | null {
  const parse = (v: string) => {
    const m = /^(-?)(\d+)(?:\.(\d{0,8}))?$/.exec(v.trim());
    if (!m) return null;
    return (
      (m[1] ? -1n : 1n) * BigInt(m[2] + (m[3] || "").padEnd(8, "0"))
    );
  };
  const x = parse(a),
    y = parse(b);
  if (x === null || y === null) return null;
  const d = x - y,
    abs = d < 0n ? -d : d,
    digits = abs.toString().padStart(9, "0");
  return (
    (d < 0n ? "-" : "") + digits.slice(0, -8) + "." + digits.slice(-8)
  );
}
