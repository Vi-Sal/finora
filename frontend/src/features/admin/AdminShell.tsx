import { LanguagePicker } from "../../i18n/LanguagePicker";
import { tr } from "../../i18n/core";
import { lazy, Suspense, useState } from "react";
import { Link, Navigate, Route, Routes, useLocation } from "react-router-dom";
import { useQueryClient } from "@tanstack/react-query";
import { LogOut, Menu, Moon, Palette, PanelLeftClose, Sun } from "lucide-react";
import { GlassNavbar, GlassSidebar } from "../../components/glass/Controls";
import { Brand, Busy } from "../../components/glass/System";
import { GlassModal } from "../../components/ui/dialog";
import { allowedMenus, NavItems } from "../../app/navigation";
import { api } from "../../services/api";
import { useAppearance } from "../../themes/appearance";
import type { Profile } from "../../types";
import { StepUpProvider } from "./common";
import { Avatar, ownAvatarUrl } from "../../components/ui/avatar";

const AppearanceStudio = lazy(() => import("../appearance/AppearanceStudio"));
const Dashboard = lazy(() => import("./AdminDashboard")),
  Users = lazy(() => import("./AdminUsers")),
  UserDetail = lazy(() => import("./AdminUserDetail")),
  Analytics = lazy(() => import("./AdminAnalytics")),
  Categories = lazy(() => import("./AdminCategories")),
  Health = lazy(() => import("../financial-health/AdminHealth")),
  Audit = lazy(() => import("./AdminMonitoring").then((m) => ({ default: m.AuditLogs }))),
  Telegram = lazy(() => import("./AdminMonitoring").then((m) => ({ default: m.TelegramPage }))),
  System = lazy(() => import("./AdminMonitoring").then((m) => ({ default: m.SystemPage }))),
  Settings = lazy(() => import("./AdminAccount").then((m) => ({ default: m.AdminSettings }))),
  Security = lazy(() => import("./AdminAccount").then((m) => ({ default: m.AdminSecurity })));

/** Routes the administrator console implements (menus outside this list are ignored). */
const ADMIN_ROUTES = [
  "/admin/dashboard",
  "/admin/users",
  "/admin/analytics",
  "/admin/financial-health",
  "/admin/categories",
  "/admin/audit-logs",
  "/admin/telegram",
  "/admin/system",
  "/admin/settings",
  "/admin/security",
];

export async function signOut(client: ReturnType<typeof useQueryClient>) {
  await api("/auth/logout", "POST").catch(() => undefined);
  client.clear();
  sessionStorage.clear();
  location.assign("/");
}

export default function AdminShell({ user }: { user: Profile }) {
  const { pathname } = useLocation(),
    client = useQueryClient(),
    updateAppearance = useAppearance((s) => s.update),
    appearance = useAppearance((s) => s.settings);
  const [collapse, setCollapse] = useState(false),
    [more, setMore] = useState(false);
  const menus = allowedMenus(user.menus, ADMIN_ROUTES),
    paths = menus.map((m) => m.path),
    home = paths.includes(user.default_route || "") ? user.default_route! : paths[0] || "/admin/dashboard",
    has = (p: string) => paths.includes(p);
  // Appearance is saved through /account/appearance, which the administrator may use (display only).
  const dark = document.documentElement.dataset.appearance === "dark";
  const changeTheme = () => void updateAppearance({ appearance_mode: dark ? "LIGHT" : "DARK" });
  const nav = (
    <>
      <NavItems menus={menus} grouped onNavigate={() => setMore(false)} />
      <button className="nav-logout" onClick={() => signOut(client)}>
        <LogOut size={19} />
        <span>{tr("Sign out")}</span>
      </button>
    </>
  );
  const crumb = menus.find((m) => pathname.startsWith(m.path))?.label || tr("Dashboard");
  return (
    <StepUpProvider>
      <div className={"workspace admin-console " + (collapse ? "collapsed " : "") + (appearance.interface_density === "COMPACT" ? "compact" : "")}>
        <GlassSidebar>
          <Link to={home} className="admin-brand">
            <Brand />
            <span className="admin-badge">{tr("Admin Console")}</span>
          </Link>
          <nav>{nav}</nav>
          <Link className="profile-button" to={has("/admin/settings") ? "/admin/settings" : home}>
            <Avatar name={user.full_name} text={user.full_name[0]} src={ownAvatarUrl(user.avatar_version)} />
            <span>
              <strong>{user.full_name}</strong>
              <small>{tr("Administrator")}</small>
            </span>
          </Link>
        </GlassSidebar>
        <main className="main-pane">
          <GlassNavbar>
            <button className="icon collapse" title={tr("Toggle sidebar")} onClick={() => setCollapse(!collapse)}>
              <PanelLeftClose size={19} />
            </button>
            <span className="crumb">
              {tr("Admin Console")} <span>/</span> {crumb}
            </span>
            <Link to={home} className="mobile-brand">
              <Brand />
            </Link>
            <div className="top-actions">
              <LanguagePicker account />
              <button className="icon" aria-label={tr("Toggle theme")} onClick={changeTheme}>
                {dark ? <Moon size={17} /> : <Sun size={17} />}
              </button>
              <Link className="icon secondary appearance-shortcut" to="/admin/settings/appearance" aria-label={tr("Appearance Studio")} title={tr("Appearance Studio")}>
                <Palette size={17} />
              </Link>
              <button className="icon admin-menu-button" aria-label={tr("Open navigation")} onClick={() => setMore(true)}>
                <Menu size={17} />
              </button>
            </div>
          </GlassNavbar>
          <section className="page-content">
            <Suspense fallback={<Busy />}>
              <Routes>
                {has("/admin/dashboard") && <Route path="/admin/dashboard" element={<Dashboard />} />}
                {has("/admin/users") && <Route path="/admin/users" element={<Users />} />}
                {has("/admin/users") && <Route path="/admin/users/:userId" element={<UserDetail />} />}
                {has("/admin/financial-health") && <Route path="/admin/financial-health" element={<Health />} />}
                {has("/admin/analytics") && <Route path="/admin/analytics" element={<Analytics />} />}
                {has("/admin/categories") && <Route path="/admin/categories" element={<Categories />} />}
                {has("/admin/audit-logs") && <Route path="/admin/audit-logs" element={<Audit />} />}
                {has("/admin/telegram") && <Route path="/admin/telegram" element={<Telegram />} />}
                {has("/admin/system") && <Route path="/admin/system" element={<System />} />}
                {has("/admin/settings") && <Route path="/admin/settings" element={<Settings user={user} />} />}
                <Route path="/admin/settings/appearance" element={<AppearanceStudio />} />
                {has("/admin/security") && <Route path="/admin/security" element={<Security user={user} />} />}
                {/* Personal-finance routes and anything unknown lead back to the console. */}
                <Route path="*" element={<Navigate to={home} replace />} />
              </Routes>
            </Suspense>
          </section>
        </main>
      </div>
      {more && (
        <GlassModal title={tr("Admin Console")} onClose={() => setMore(false)}>
          <nav className="mobile-menu">{nav}</nav>
        </GlassModal>
      )}
    </StepUpProvider>
  );
}
