import { tr } from "../i18n/core";
import { NavLink } from "react-router-dom";
import {
  Activity,
  HeartPulse,
  ArrowLeftRight,
  CalendarDays,
  ChartColumn,
  ChartNoAxesColumnIncreasing,
  ChartNoAxesCombined,
  ChartPie,
  Circle,
  House,
  LayoutDashboard,
  Repeat2,
  ScrollText,
  Send,
  Settings,
  ShieldCheck,
  Tags,
  Target,
  Users,
  Wallet,
  type LucideIcon,
} from "lucide-react";
import type { MenuItem } from "../types";

/**
 * Trusted icon registry: backend menu icons are names, mapped here to bundled components. Unknown
 * names fall back to a neutral icon; nothing returned by the server is ever executed.
 */
const ICONS: Record<string, LucideIcon> = {
  house: House,
  "layout-dashboard": LayoutDashboard,
  "arrow-left-right": ArrowLeftRight,
  wallet: Wallet,
  "chart-pie": ChartPie,
  target: Target,
  repeat: Repeat2,
  "calendar-days": CalendarDays,
  "chart-column": ChartNoAxesColumnIncreasing,
  "chart-bar": ChartColumn,
  settings: Settings,
  users: Users,
  "chart-no-axes-combined": ChartNoAxesCombined,
  "scroll-text": ScrollText,
  send: Send,
  activity: Activity,
  "heart-pulse": HeartPulse,
  "shield-check": ShieldCheck,
  tags: Tags,
};
export const icon = (name: string): LucideIcon => ICONS[name] || Circle;

export const GROUP_LABELS: Record<string, string> = {
  PERSONAL: "",
  FINANCE: "",
  ACCOUNT: "Account",
  MANAGEMENT: "Management",
  MONITORING: "Monitoring",
};

/**
 * Keeps only menus whose path is an implemented route of this shell (internal paths only), in
 * server order; children are filtered the same way.
 */
export function allowedMenus(menus: MenuItem[] | undefined, routes: string[]): MenuItem[] {
  const ok = (m: MenuItem) => typeof m.path === "string" && m.path.startsWith("/") && !m.path.startsWith("//") && routes.includes(m.path);
  return (menus || [])
    .filter(ok)
    .map((m) => ({ ...m, label: tr(m.label), children: (m.children || []).filter(ok).map(c => ({...c, label: tr(c.label)})) }))
    .sort((a, b) => a.order - b.order);
}

export function NavItems({
  menus,
  grouped = false,
  onNavigate,
}: {
  menus: MenuItem[];
  grouped?: boolean;
  onNavigate?: () => void;
}) {
  const link = (m: MenuItem) => {
    const I = icon(m.icon);
    return (
      <NavLink aria-label={m.label} title={m.label} key={m.code} to={m.path} onClick={onNavigate}>
        <I size={19} />
        <span>{m.label}</span>
      </NavLink>
    );
  };
  if (!grouped) return <>{menus.flatMap((m) => [link(m), ...(m.children || []).map(link)])}</>;
  const groups: [string, MenuItem[]][] = [];
  for (const m of menus) {
    const g = groups.find(([k]) => k === m.group);
    if (g) g[1].push(m);
    else groups.push([m.group, [m]]);
  }
  return (
    <>
      {groups.map(([g, items]) => (
        <div className="nav-group" key={g}>
          {GROUP_LABELS[g] && <span className="nav-group-label">{tr(GROUP_LABELS[g])}</span>}
          {items.flatMap((m) => [link(m), ...(m.children || []).map(link)])}
        </div>
      ))}
    </>
  );
}
