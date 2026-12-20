import { tr } from "../../i18n/core";
import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { useQueryClient } from "@tanstack/react-query";
import { MoreHorizontal, Search } from "lucide-react";
import { Card, Empty, ErrorBox, GlassSkeleton } from "../../components/glass/System";
import { api, useData } from "../../services/api";
import { useUI } from "../../stores/ui";
import type { Datum } from "../../types";
import { ConfirmDialog, count, day, Kpi, Pager, qs, StatusPill, useStepUp, when } from "./common";
import { Avatar, userAvatarUrl } from "../../components/ui/avatar";

type Page = { content: Datum[]; page: number; size: number; total_elements: number; total_pages: number };
export type UserAction = { kind: "suspend" | "activate" | "delete" | "restore" | "reset" | "sessions"; user: Datum };

export default function AdminUsers() {
  const [search, setSearch] = useState(""),
    [q, setQ] = useState(""),
    [status, setStatus] = useState(""),
    [telegram, setTelegram] = useState(""),
    [sort, setSort] = useState("created_at"),
    [dir, setDir] = useState("desc"),
    [size, setSize] = useState(20),
    [page, setPage] = useState(0),
    [action, setAction] = useState<UserAction | null>(null);
  // Debounced search; any filter change returns to the first page.
  useEffect(() => {
    const t = setTimeout(() => {
      setQ(search.trim());
      setPage(0);
    }, 350);
    return () => clearTimeout(t);
  }, [search]);
  const stats = useData<Datum>("/admin/users/statistics"),
    list = useData<Page>("/admin/users" + qs({ q, status, telegram, sort, dir, size, page }));
  const go = useNavigate();
  const sortBy = (k: string) => {
    if (sort === k) setDir(dir === "asc" ? "desc" : "asc");
    else {
      setSort(k);
      setDir(k === "username" || k === "full_name" ? "asc" : "desc");
    }
    setPage(0);
  };
  const th = (k: string, label: string) => (
    <th>
      <button className="th-sort" onClick={() => sortBy(k)} aria-sort={sort === k ? (dir === "asc" ? "ascending" : "descending") : "none"}>
        {tr(label)} {sort === k ? (dir === "asc" ? "↑" : "↓") : ""}
      </button>
    </th>
  );
  const s = stats.data;
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("MANAGEMENT")}</p>
          <h1>{tr("User Management")}</h1>
          <p>{tr("Personal accounts only. Financial records are never editable here.")}</p>
        </div>
      </div>
      <div className="admin-kpis">
        {!s ? (
          [0, 1, 2, 3, 4, 5].map((i) => <div className="card admin-kpi" key={i}><GlassSkeleton /></div>)
        ) : (
          <>
            <Kpi label={tr("Total users")} value={count(s.total)} />
            <Kpi label={tr("Active")} value={count(s.active)} />
            <Kpi label={tr("Suspended")} value={count(s.suspended)} />
            <Kpi label={tr("Deleted")} value={count(s.deleted)} />
            <Kpi label={tr("New this month")} value={count(s.new_this_month)} />
            <Kpi label={tr("Telegram connected")} value={count(s.telegram_connected)} />
          </>
        )}
      </div>
      <Card>
        <div className="admin-filters">
          <label className="search-field">
            <Search size={15} />
            <input aria-label={tr("Search users")} placeholder={tr("Search name or username")} value={search} onChange={(e) => setSearch(e.target.value)} />
          </label>
          <select aria-label={tr("Status")} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
            <option value="">{tr("All statuses")}</option>
            <option value="ACTIVE">{tr("Active")}</option>
            <option value="SUSPENDED">{tr("Suspended")}</option>
            <option value="DELETED">{tr("Deleted")}</option>
          </select>
          <select aria-label="Telegram" value={telegram} onChange={(e) => { setTelegram(e.target.value); setPage(0); }}>
            <option value="">{tr("Any Telegram")}</option>
            <option value="connected">{tr("Telegram connected")}</option>
            <option value="none">{tr("Not connected")}</option>
          </select>
          <select aria-label={tr("Page size")} value={size} onChange={(e) => { setSize(Number(e.target.value)); setPage(0); }}>
            {[20, 50, 100].map((n) => <option key={n} value={n}>{n} {tr("per page")}</option>)}
          </select>
        </div>
        {list.error ? (
          <ErrorBox error={list.error} retry={() => list.refetch()} />
        ) : list.isLoading ? (
          <GlassSkeleton />
        ) : !list.data?.content.length ? (
          <Empty title={tr("No users match")}>{tr("Try another search or filter.")}</Empty>
        ) : (
          <div className="table-scroll">
            <table className="admin-table">
              <thead>
                <tr>
                  {th("full_name", "User")}
                  {th("username", "Username")}
                  <th>{tr("Phone")}</th>
                  <th>{tr("Role")}</th>
                  {th("status", "Status")}
                  <th>Telegram</th>
                  {th("created_at", "Registered")}
                  {th("last_login", "Last login")}
                  <th>{tr("Last activity")}</th>
                  <th aria-label={tr("Actions")} />
                </tr>
              </thead>
              <tbody>
                {list.data.content.map((u) => (
                  <tr key={String(u.id)}>
                    <td>
                      <Link className="user-cell" to={`/admin/users/${u.id}`}>
                        <Avatar name={u.full_name} src={userAvatarUrl(u.id, u.avatar_version)} />
                        {u.full_name}
                      </Link>
                    </td>
                    <td>{u.username}</td>
                    <td>{u.phone_masked || "—"}</td>
                    <td>{tr("User")}</td>
                    <td><StatusPill status={String(u.status)} /></td>
                    <td>{u.telegram_connected ? "✓ " + (u.telegram_username ? "@" + u.telegram_username : tr("Connected")) : "—"}</td>
                    <td>{day(u.created_at)}</td>
                    <td>{when(u.last_login)}</td>
                    <td>{when(u.last_activity)}</td>
                    <td>
                      <RowMenu user={u} onView={() => go(`/admin/users/${u.id}`)} onAction={setAction} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {list.data && <Pager page={list.data.page} pages={list.data.total_pages} total={list.data.total_elements} onPage={setPage} />}
      </Card>
      {action && <UserActionDialog action={action} onClose={() => setAction(null)} />}
    </div>
  );
}

function RowMenu({ user, onView, onAction }: { user: Datum; onView: () => void; onAction: (a: UserAction) => void }) {
  const [open, setOpen] = useState(false);
  const item = (label: string, kind: UserAction["kind"]) => (
    <button role="menuitem" onClick={() => { setOpen(false); onAction({ kind, user }); }}>{tr(label)}</button>
  );
  return (
    <div className="row-menu">
      <button className="icon" aria-label={`Actions for ${user.username}`} aria-expanded={open} onClick={() => setOpen(!open)}>
        <MoreHorizontal size={16} />
      </button>
      {open && (
        <div className="row-menu-list" role="menu" onMouseLeave={() => setOpen(false)}>
          <button role="menuitem" onClick={onView}>{tr("View details")}</button>
          {user.status === "ACTIVE" && item("Suspend", "suspend")}
          {user.status === "SUSPENDED" && item("Reactivate", "activate")}
          {user.status === "ACTIVE" && item("Request password reset", "reset")}
          {user.status !== "DELETED" && item("Sign out everywhere", "sessions")}
          {user.status !== "DELETED" ? item("Delete account", "delete") : item("Restore account", "restore")}
        </div>
      )}
    </div>
  );
}

/** Confirmation dialogs for every sensitive user action; success only after the server confirms. */
export function UserActionDialog({ action, onClose }: { action: UserAction; onClose: () => void }) {
  const client = useQueryClient(),
    stepUp = useStepUp();
  const u = action.user,
    id = String(u.id),
    who = (
      <p>
        <strong>{u.full_name}</strong> ({u.username}{tr(") · current status")} <StatusPill status={String(u.status)} />
      </p>
    );
  const done = async (message: string) => {
    await client.invalidateQueries();
    useUI.getState().notify(message);
  };
  switch (action.kind) {
    case "suspend":
      return (
        <ConfirmDialog title={tr("Suspend account")} confirmLabel={tr("Confirm suspension")} danger onClose={onClose}
          onConfirm={async (reason) => {
            await stepUp(() => api(`/admin/users/${id}/status`, "PATCH", { status: "SUSPENDED", reason }));
            await done("Account suspended");
          }}>
          {who}
          <p>{tr("Their sessions end now, they can't sign in or use Finora Bot, and scheduled payments pause. All financial data is kept. They're told through Telegram.")}</p>
        </ConfirmDialog>
      );
    case "activate":
      return (
        <ConfirmDialog title={tr("Reactivate account")} confirmLabel={tr("Reactivate")} onClose={onClose}
          onConfirm={async (reason) => {
            await stepUp(() => api(`/admin/users/${id}/status`, "PATCH", { status: "ACTIVE", reason }));
            await done("Account reactivated");
          }}>
          {who}
          <p>{tr("They can sign in again. Missed recurring payments are not replayed automatically.")}</p>
        </ConfirmDialog>
      );
    case "delete":
      return (
        <ConfirmDialog title={tr("Delete account")} confirmLabel={tr("Delete account")} danger typeToConfirm={String(u.username)} onClose={onClose}
          onConfirm={async (reason, typed) => {
            await stepUp(() => api(`/admin/users/${id}`, "DELETE", { reason, confirm_username: typed }));
            await done("Account deleted (records preserved)");
          }}>
          {who}
          <p>{tr("Access is disabled and sessions end.")} <strong>{tr("All financial records are preserved")}</strong>{tr(": this deactivates the account, it doesn't erase data. It can be restored later.")}</p>
        </ConfirmDialog>
      );
    case "restore":
      return (
        <ConfirmDialog title={tr("Restore account")} confirmLabel={tr("Restore")} onClose={onClose}
          onConfirm={async (reason) => {
            await stepUp(() => api(`/admin/users/${id}/restore`, "POST", { reason }));
            await done("Account restored");
          }}>
          {who}
          <p>{tr("The account becomes active again with all of its data.")}</p>
        </ConfirmDialog>
      );
    case "reset":
      return (
        <ConfirmDialog title={tr("Request password reset")} confirmLabel={tr("Send reset request")} onClose={onClose}
          onConfirm={async (reason) => {
            const r = await stepUp(() => api<{ status: string }>(`/admin/users/${id}/reset-password`, "POST", { reason }));
            await done(r.status === "NOTIFICATION_SENT" ? "Reset request sent to the user's Telegram" : "Telegram delivery failed — the user wasn't notified");
          }}>
          {who}
          <p>{tr("Finora asks the user, in their own Telegram chat, to choose a new password through")} <em>{tr("Forgot password")}</em>{tr(". You never see a code or password, and their current password keeps working until they finish.")}</p>
        </ConfirmDialog>
      );
    case "sessions":
      return (
        <ConfirmDialog title={tr("Sign out everywhere")} confirmLabel={tr("End all sessions")} danger onClose={onClose}
          onConfirm={async (reason) => {
            const r = await stepUp(() => api<{ revoked: number }>(`/admin/users/${id}/revoke-sessions`, "POST", { reason }));
            await done(`${r.revoked} ${tr("session(s) ended")}`);
          }}>
          {who}
          <p>{tr("Every browser where this user is signed in is signed out at once.")}</p>
        </ConfirmDialog>
      );
  }
}
