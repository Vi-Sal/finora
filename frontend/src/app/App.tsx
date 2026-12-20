import { useTranslation } from "react-i18next";
import { LanguagePicker, useAccountLanguage } from "../i18n/LanguagePicker";
import { localMessage, tr } from "../i18n/core";
import { GlassSidebar, GlassNavbar } from "../components/glass/Controls";
import { lazy, useState, useEffect, Suspense } from "react";
import {
  Routes,
  Route,
  Navigate,
  NavLink,
  Link,
  useLocation,
  useNavigate,
} from "react-router-dom";
import { useQueryClient } from "@tanstack/react-query";
import {
  House,
  ArrowLeftRight,
  Target,
  Bell,
  Plus,
  PanelLeftClose,
  Eye,
  EyeOff,
  Menu,
  Sun,
  Moon,
  ChevronDown,
  HeartPulse,
  Palette,
} from "lucide-react";
import { api, useData, useSave, ApiError } from "../services/api";
import { useLiveUpdates } from "../services/live";
import { Workspace } from "./context";
import { allowedMenus, NavItems } from "./navigation";
import { useUI } from "../stores/ui";
import { Brand, Busy, ErrorBox, Empty } from "../components/glass/System";
import { GlassModal } from "../components/ui/dialog";
import type { Datum, Profile, Preferences } from "../types";
import Login from "../features/auth/Login";
import ForcedPasswordChange from "../features/auth/ChangePassword";
import { Avatar, ownAvatarUrl } from "../components/ui/avatar";
import { FinoraAmbientBackground } from "../components/theme/FinoraAmbientBackground";
import { useAppearance } from "../themes/appearance";
const QuickAdd = lazy(() =>
  import("../components/forms/QuickAdd").then((m) => ({ default: m.QuickAdd })),
);
const Dashboard = lazy(() => import("../features/dashboard/Overview")),
  Demo = lazy(() =>
    import("../features/dashboard/Overview").then((x) => ({ default: x.Demo })),
  ),
  Onboarding = lazy(() => import("../features/onboarding/Onboarding")),
  Transactions = lazy(() => import("../features/transactions/Transactions")),
  Wallets = lazy(() => import("../features/wallets/Wallets")),
  Budgets = lazy(() => import("../features/budgets/Budgets")),
  Savings = lazy(() => import("../features/savings/Savings")),
  Recurring = lazy(() => import("../features/recurring/Recurring")),
  Calendar = lazy(() => import("../features/calendar/Calendar")),
  Analytics = lazy(() => import("../features/analytics/Analytics")),
  Health = lazy(() => import("../features/financial-health/Health")),
  SettingsView = lazy(() => import("../features/settings/Settings")),
  AppearanceStudio = lazy(() => import("../features/appearance/AppearanceStudio"));
/** Routes implemented by the personal (USER) shell; menus outside this list are ignored. */
const USER_ROUTES = [
  "/dashboard",
  "/transactions",
  "/wallets",
  "/budgets",
  "/savings",
  "/recurring",
  "/calendar",
  "/analytics",
  "/financial-health",
  "/settings",
];
const AdminShell = lazy(() => import("../features/admin/AdminShell"));
export default function App() {
  useTranslation();
  return (
    <>
      <FinoraAmbientBackground />
      <Routes>
        <Route path="/demo" element={<Demo />} />
        <Route path="*" element={<Session />} />
      </Routes>
    </>
  );
}
function Session() {
  const me = useData<Profile>("/auth/me"),
    prefs = useData<Preferences>(
      "/preferences",
      !!me.data && !me.data.must_change_password,
    ),
    client = useQueryClient(),
    go = useNavigate();
  useEffect(() => {
    const expired = () => {
      client.clear();
      go("/?auth=expired", { replace: true });
    };
    const recheck = () => me.refetch();
    window.addEventListener("finora-expired", expired);
    window.addEventListener("finora-password-change", recheck);
    return () => {
      window.removeEventListener("finora-expired", expired);
      window.removeEventListener("finora-password-change", recheck);
    };
  }, [client, go]);
  // Finora 2.0: the account's appearance arrives with /me; signed-out screens keep the cached one.
  useEffect(() => {
    useAppearance.getState().setRemote(!!me.data);
    if (me.data?.appearance) useAppearance.getState().hydrate(me.data.appearance);
  }, [me.data]);
  useEffect(() => {
    if (prefs.data) useUI.getState().setPrivacy(prefs.data.privacy);
  }, [prefs.data?.privacy]);
  useAccountLanguage(prefs.data?.language);
  if (me.isLoading) return <Busy />;
  if (me.error instanceof ApiError && me.error.status === 401) return <Login />;
  if (me.error || prefs.error)
    return (
      <div className="session-error">
        <Brand />
        <ErrorBox
          error={me.error || prefs.error}
          retry={() => {
            me.refetch();
            if (me.data) prefs.refetch();
          }}
        />
        <Link to="/demo">{tr("Explore the demo")}</Link>
      </div>
    );
  if (me.data && me.data.role !== "USER" && me.data.role !== "ADMIN") return <NoAccess />;
  if (me.data?.must_change_password)
    return <ForcedPasswordChange username={me.data.username || ""} fullName={me.data.full_name} />;
  if (!me.data || !prefs.data) return <Busy />;
  if (me.data.role === "ADMIN")
    return (
      <Suspense fallback={<Busy />}>
        <AdminShell user={me.data} />
      </Suspense>
    );
  if (!prefs.data.onboarded) return <Onboarding user={me.data} />;
  return <Shell user={me.data} prefs={prefs.data} />;
}
/** Signed in, but the account has no valid role: nothing is shown (deny by default). */
function NoAccess() {
  return (
    <div className="session-error">
      <Brand />
      <Empty title={tr("This account has no access")}>
        {tr("Contact Finora support. You can sign out and try another account.")}
      </Empty>
      <button
        className="primary"
        onClick={async () => {
          await api("/auth/logout", "POST").catch(() => undefined);
          location.assign("/");
        }}
      >
        {tr("Sign out")}
      </button>
    </div>
  );
}
function Shell({ user, prefs }: { user: Profile; prefs: Preferences }) {
  const { pathname } = useLocation(),
    go = useNavigate(),
    save = useSave(),
    { privacy, setPrivacy } = useUI(),
    appearance = useAppearance((s) => s.settings),
    updateAppearance = useAppearance((s) => s.update);
  const [collapse, setCollapseState] = useState(
      appearance.sidebar_mode === "COLLAPSED" ||
        (appearance.sidebar_mode === "REMEMBER" && appearance.sidebar_collapsed),
    ),
    [more, setMore] = useState(false),
    [panel, setPanel] = useState(""),
    [entry, setEntry] = useState<{ initial?: Datum; date?: string } | null>(
      null,
    ),
    notices = useData<Datum[]>("/notifications");
  // Real-time refresh when data changes elsewhere (Telegram, another tab, recurring runs).
  useLiveUpdates();
  // Navigation comes from /me (database-driven menus), limited to routes this shell implements.
  const menus = allowedMenus(user.menus, USER_ROUTES),
    paths = menus.flatMap((m) => [m.path, ...(m.children || []).map((c) => c.path)]),
    home = paths.includes(user.default_route || "") ? user.default_route! : paths[0] || "/dashboard";
  const add = (initial?: Datum, date?: string) => setEntry({ initial, date }),
    nav = <NavItems menus={menus} onNavigate={() => setMore(false)} />;
  // As before 2.0, the eye button is remembered for the account (user_preferences.privacy,
  // shown in Appearance Studio as "Hide balances by default").
  const privacyToggle = () => {
    setPrivacy(!privacy);
    void updateAppearance({ hide_balances_by_default: !privacy });
  };
  const dark = document.documentElement.dataset.appearance === "dark";
  const changeTheme = () => updateAppearance({ appearance_mode: dark ? "LIGHT" : "DARK" });
  useEffect(() => {
    setCollapseState(
      appearance.sidebar_mode === "COLLAPSED" ||
        (appearance.sidebar_mode === "REMEMBER" && appearance.sidebar_collapsed),
    );
  }, [appearance.sidebar_mode, appearance.sidebar_collapsed]);
  const setCollapse = (v: boolean) => {
    setCollapseState(v);
    if (appearance.sidebar_mode === "REMEMBER") updateAppearance({ sidebar_collapsed: v });
  };
  return (
    <Workspace.Provider value={{ user, prefs, add }}>
      <div
        className={
          "workspace " +
          (collapse ? "collapsed " : "") +
          (appearance.interface_density === "COMPACT" ? "compact" : "")
        }
      >
        <GlassSidebar>
          <Link to="/dashboard">
            <Brand />
          </Link>
          <nav>{nav}</nav>
          <Link className="profile-button" to="/settings">
            <Avatar name={user.full_name} text={user.full_name[0]} src={ownAvatarUrl(user.avatar_version)} />
            <span>
              <strong>{user.full_name}</strong>
              <small>{tr("Personal account")}</small>
            </span>
            <ChevronDown size={14} />
          </Link>
        </GlassSidebar>
        <main className="main-pane">
          <GlassNavbar>
            <button
              className="icon collapse"
              title={tr("Toggle sidebar")}
              onClick={() => setCollapse(!collapse)}
            >
              <PanelLeftClose size={19} />
            </button>
            <span className="crumb">
              {tr("Workspace")} <span>/</span>{" "}
              {menus.find((m) => m.path === pathname)?.label || tr("Dashboard")}
            </span>
            <Link to="/dashboard" className="mobile-brand">
              <Brand />
            </Link>
            <div className="top-actions">
              <LanguagePicker account />
              <button
                className="icon"
                aria-label={tr("Toggle privacy")}
                aria-pressed={privacy}
                title={privacy ? tr("Show amounts") : tr("Hide amounts")}
                onClick={privacyToggle}
              >
                {privacy ? <EyeOff size={17} /> : <Eye size={17} />}
              </button>
              <button
                className="icon"
                aria-label={tr("Toggle theme")}
                title={dark ? tr("Switch to light") : tr("Switch to dark")}
                onClick={changeTheme}
              >
                {dark ? <Moon size={17} /> : <Sun size={17} />}
              </button>
              <Link className="icon secondary appearance-shortcut" to="/settings/appearance" aria-label={tr("Appearance Studio")} title={tr("Appearance Studio")}>
                <Palette size={17} />
              </Link>
              <button
                className="icon notification-button"
                aria-label={tr("Notifications")}
                onClick={() => setPanel("notifications")}
              >
                <Bell size={17} />
                {notices.data?.some((n) => !n.is_read) && <i />}
              </button>
              <button className="primary top-add" onClick={() => add()}>
                <Plus size={16} />
                {tr("Quick add")}
              </button>
            </div>
          </GlassNavbar>
          <section className="page-content">
            <Suspense fallback={<Busy />}>
              <Routes>
                {paths.includes("/dashboard") && <Route path="/dashboard" element={<Dashboard />} />}
                {paths.includes("/transactions") && <Route path="/transactions" element={<Transactions />} />}
                {paths.includes("/wallets") && <Route path="/wallets" element={<Wallets />} />}
                {paths.includes("/budgets") && <Route path="/budgets" element={<Budgets />} />}
                {paths.includes("/savings") && <Route path="/savings" element={<Savings />} />}
                {paths.includes("/recurring") && <Route path="/recurring" element={<Recurring />} />}
                {paths.includes("/calendar") && <Route path="/calendar" element={<Calendar />} />}
                {paths.includes("/financial-health") && <Route path="/financial-health" element={<Health />} />}
                {paths.includes("/analytics") && <Route path="/analytics" element={<Analytics />} />}
                {paths.includes("/settings") && <Route path="/settings" element={<SettingsView />} />}
                <Route path="/settings/appearance" element={<AppearanceStudio />} />
                {/* Unknown or unauthorised paths (including /admin/*) go to the role's home. */}
                <Route path="*" element={<Navigate to={home} replace />} />
              </Routes>
            </Suspense>
          </section>
        </main>
        <nav className="bottom-nav">
          {paths.includes("/dashboard") && (
            <NavLink to="/dashboard">
              <House />
              {tr("Home")}
            </NavLink>
          )}
          {paths.includes("/transactions") && (
            <NavLink to="/transactions">
              <ArrowLeftRight />
              {tr("Activity")}
            </NavLink>
          )}
          <button
            className="mobile-add"
            aria-label={tr("Quick add transaction")}
            onClick={() => add()}
          >
            <Plus />
          </button>
          {paths.includes("/financial-health") ? (
            <NavLink to="/financial-health">
              <HeartPulse />
              {tr("Health")}
            </NavLink>
          ) : (
            paths.includes("/savings") && (
              <NavLink to="/savings">
                <Target />
                {tr("Savings")}
              </NavLink>
            )
          )}
          <button className="nav-more" aria-expanded={more} onClick={() => setMore(!more)}>
            <Menu />
            {tr("More")}
          </button>
        </nav>
      </div>
      {more && (
        <GlassModal title={tr("Navigation")} onClose={() => setMore(false)}>
          <nav className="mobile-menu">{nav}</nav>
        </GlassModal>
      )}
      {entry && (
        <Suspense fallback={<Busy />}>
          <QuickAdd {...entry} onClose={() => setEntry(null)} />
        </Suspense>
      )}
      {panel === "notifications" && (
        <GlassModal title={tr("Notifications")} onClose={() => setPanel("")}>
          {notices.isLoading ? (
            <Busy />
          ) : notices.error ? (
            <ErrorBox error={notices.error} />
          ) : notices.data?.length ? (
            <>
              <button
                className="text-button"
                onClick={() => save.mutate({ path: "/notifications/read-all" })}
              >
                {tr("Mark all as read")}
              </button>
              {notices.data.map((n) => (
                <button
                  className="notice"
                  key={String(n.id)}
                  onClick={() => {
                    save.mutate({
                      path: "/notifications/" + n.id + "/read",
                      method: "PATCH",
                    });
                    setPanel("");
                    go(String(n.path));
                  }}
                >
                  <strong>
                    {n.is_read ? "" : "● "}
                    {n.title}
                  </strong>
                  <span>{localMessage(String(n.body))}</span>
                  <small>
                    {new Date(String(n.created_at)).toLocaleDateString()}
                  </small>
                </button>
              ))}
            </>
          ) : (
            <Empty title={tr("You’re all caught up")} />
          )}
        </GlassModal>
      )}
    </Workspace.Provider>
  );
}
