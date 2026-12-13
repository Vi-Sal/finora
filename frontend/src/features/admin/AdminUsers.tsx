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
        {label} {sort === k ? (dir === "asc" ? "↑" : "↓") : ""}
      </button>
    </th>
  );
  const s = stats.data;
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">MANAGEMENT</p>
          <h1>User Management</h1>
          <p>Personal accounts only. Financial records are never editable here.</p>
        </div>
      </div>
      <div className="admin-kpis">
        {!s ? (
          [0, 1, 2, 3, 4, 5].map((i) => <div className="card admin-kpi" key={i}><GlassSkeleton /></div>)
        ) : (
          <>
            <Kpi label="Total users" value={count(s.total)} />
            <Kpi label="Active" value={count(s.active)} />
            <Kpi label="Suspended" value={count(s.suspended)} />
            <Kpi label="Deleted" value={count(s.deleted)} />
            <Kpi label="New this month" value={count(s.new_this_month)} />
            <Kpi label="Telegram connected" value={count(s.telegram_connected)} />
          </>
        )}
      </div>
      <Card>
        <div className="admin-filters">
          <label className="search-field">
            <Search size={15} />
            <input aria-label="Search users" placeholder="Search name or username" value={search} onChange={(e) => setSearch(e.target.value)} />
          </label>
          <select aria-label="Status" value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
            <option value="">All statuses</option>
            <option value="ACTIVE">Active</option>
            <option value="SUSPENDED">Suspended</option>
            <option value="DELETED">Deleted</option>
          </select>
          <select aria-label="Telegram" value={telegram} onChange={(e) => { setTelegram(e.target.value); setPage(0); }}>
            <option value="">Any Telegram</option>
            <option value="connected">Telegram connected</option>
            <option value="none">Not connected</option>
          </select>
          <select aria-label="Page size" value={size} onChange={(e) => { setSize(Number(e.target.value)); setPage(0); }}>
            {[20, 50, 100].map((n) => <option key={n} value={n}>{n} per page</option>)}
          </select>
        </div>
        {list.error ? (
          <ErrorBox error={list.error} retry={() => list.refetch()} />
        ) : list.isLoading ? (
          <GlassSkeleton />
        ) : !list.data?.content.length ? (
          <Empty title="No users match">Try another search or filter.</Empty>
        ) : (
          <div className="table-scroll">
            <table className="admin-table">
              <thead>
                <tr>
                  {th("full_name", "User")}
                  {th("username", "Username")}
                  <th>Phone</th>
                  <th>Role</th>
                  {th("status", "Status")}
                  <th>Telegram</th>
                  {th("created_at", "Registered")}
                  {th("last_login", "Last login")}
                  <th>Last activity</th>
                  <th aria-label="Actions" />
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
                    <td>User</td>
                    <td><StatusPill status={String(u.status)} /></td>
                    <td>{u.telegram_connected ? "✓ " + (u.telegram_username ? "@" + u.telegram_username : "Connected") : "—"}</td>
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
    <button role="menuitem" onClick={() => { setOpen(false); onAction({ kind, user }); }}>{label}</button>
  );
  return (
    <div className="row-menu">
      <button className="icon" aria-label={`Actions for ${user.username}`} aria-expanded={open} onClick={() => setOpen(!open)}>
        <MoreHorizontal size={16} />
      </button>
      {open && (
        <div className="row-menu-list" role="menu" onMouseLeave={() => setOpen(false)}>
          <button role="menuitem" onClick={onView}>View details</button>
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
        <strong>{u.full_name}</strong> ({u.username}) · current status <StatusPill status={String(u.status)} />
      </p>
    );
  const done = async (message: string) => {
    await client.invalidateQueries();
    useUI.getState().notify(message);
  };
  switch (action.kind) {
    case "suspend":
      return (
        <ConfirmDialog title="Suspend account" confirmLabel="Confirm suspension" danger onClose={onClose}
          onConfirm={async (reason) => {
            await stepUp(() => api(`/admin/users/${id}/status`, "PATCH", { status: "SUSPENDED", reason }));
            await done("Account suspended");
          }}>
          {who}
          <p>Their sessions end now, they can't sign in or use Finora Bot, and scheduled payments pause. All financial data is kept. They're told through Telegram.</p>
        </ConfirmDialog>
      );
    case "activate":
      return (
        <ConfirmDialog title="Reactivate account" confirmLabel="Reactivate" onClose={onClose}
          onConfirm={async (reason) => {
            await stepUp(() => api(`/admin/users/${id}/status`, "PATCH", { status: "ACTIVE", reason }));
            await done("Account reactivated");
          }}>
          {who}
          <p>They can sign in again. Missed recurring payments are not replayed automatically.</p>
        </ConfirmDialog>
      );
    case "delete":
      return (
        <ConfirmDialog title="Delete account" confirmLabel="Delete account" danger typeToConfirm={String(u.username)} onClose={onClose}
          onConfirm={async (reason, typed) => {
            await stepUp(() => api(`/admin/users/${id}`, "DELETE", { reason, confirm_username: typed }));
            await done("Account deleted (records preserved)");
          }}>
          {who}
          <p>Access is disabled and sessions end. <strong>All financial records are preserved</strong>: this deactivates the account, it doesn't erase data. It can be restored later.</p>
        </ConfirmDialog>
      );
    case "restore":
      return (
        <ConfirmDialog title="Restore account" confirmLabel="Restore" onClose={onClose}
          onConfirm={async (reason) => {
            await stepUp(() => api(`/admin/users/${id}/restore`, "POST", { reason }));
            await done("Account restored");
          }}>
          {who}
          <p>The account becomes active again with all of its data.</p>
        </ConfirmDialog>
      );
    case "reset":
      return (
        <ConfirmDialog title="Request password reset" confirmLabel="Send reset request" onClose={onClose}
          onConfirm={async (reason) => {
            const r = await stepUp(() => api<{ status: string }>(`/admin/users/${id}/reset-password`, "POST", { reason }));
            await done(r.status === "NOTIFICATION_SENT" ? "Reset request sent to the user's Telegram" : "Telegram delivery failed — the user wasn't notified");
          }}>
          {who}
          <p>Finora asks the user, in their own Telegram chat, to choose a new password through <em>Forgot password</em>. You never see a code or password, and their current password keeps working until they finish.</p>
        </ConfirmDialog>
      );
    case "sessions":
      return (
        <ConfirmDialog title="Sign out everywhere" confirmLabel="End all sessions" danger onClose={onClose}
          onConfirm={async (reason) => {
            const r = await stepUp(() => api<{ revoked: number }>(`/admin/users/${id}/revoke-sessions`, "POST", { reason }));
            await done(`${r.revoked} session(s) ended`);
          }}>
          {who}
          <p>Every browser where this user is signed in is signed out at once.</p>
        </ConfirmDialog>
      );
  }
}
