import { tr } from "../../i18n/core";
import { useState } from "react";
import { Link, useParams } from "react-router-dom";
import { useQueryClient } from "@tanstack/react-query";
import { ArrowLeft } from "lucide-react";
import { Card, Empty, ErrorBox, GlassSkeleton } from "../../components/glass/System";
import { api, useData } from "../../services/api";
import { money } from "../../utils/format";
import { useUI } from "../../stores/ui";
import type { Datum } from "../../types";
import { SeriesChart } from "./charts";
import { count, Pager, qs, ReadOnly, StatusPill, useStepUp, when } from "./common";
import { UserActionDialog, type UserAction } from "./AdminUsers";
import { Avatar, userAvatarUrl } from "../../components/ui/avatar";

type Detail = { overview: Datum; telegram: Datum & { notifications?: Datum }; security: Datum };
const TABS = ["Overview", "Telegram", "Financial overview", "Security", "Activity"] as const;

export default function AdminUserDetail() {
  const { userId = "" } = useParams();
  const detail = useData<Detail>(`/admin/users/${userId}`);
  const [tab, setTab] = useState<(typeof TABS)[number]>("Overview"),
    [action, setAction] = useState<UserAction | null>(null);
  if (detail.error) return <ErrorBox error={detail.error} retry={() => detail.refetch()} />;
  if (!detail.data) return <GlassSkeleton />;
  const o = detail.data.overview;
  return (
    <div className="admin-page">
      <Link to="/admin/users" className="text-button back-link">
        <ArrowLeft size={14} /> {tr("User Management")}
      </Link>
      <div className="page-head">
        <div className="user-head">
          <Avatar className="large" name={o.full_name} src={userAvatarUrl(o.id, o.avatar_version)} />
          <div>
            <h1>{o.full_name}</h1>
            <p>
              {o.username} · <StatusPill status={String(o.status)} /> {tr("· User")}
            </p>
          </div>
        </div>
      </div>
      <div className="admin-tabs" role="tablist">
        {TABS.map((t) => (
          <button key={t} role="tab" aria-selected={tab === t} className={tab === t ? "active" : ""} onClick={() => setTab(t)}>
            {tr(t)}
          </button>
        ))}
      </div>
      {tab === "Overview" && <OverviewTab id={userId} o={o} />}
      {tab === "Telegram" && <TelegramTab t={detail.data.telegram} />}
      {tab === "Financial overview" && <FinanceTab id={userId} />}
      {tab === "Security" && <SecurityTab id={userId} s={detail.data.security} user={o} onAction={setAction} />}
      {tab === "Activity" && <ActivityTab id={userId} />}
      {action && <UserActionDialog action={action} onClose={() => setAction(null)} />}
    </div>
  );
}

function Row({ k, v }: { k: string; v: unknown }) {
  return (
    <div>
      <dt>{tr(k)}</dt>
      <dd>{v == null || v === "" ? "—" : String(v)}</dd>
    </div>
  );
}

function OverviewTab({ id, o }: { id: string; o: Datum }) {
  const client = useQueryClient(),
    stepUp = useStepUp();
  const [editing, setEditing] = useState(false),
    [form, setForm] = useState({ full_name: String(o.full_name), username: String(o.username), language: String(o.language || "en"), timezone: String(o.timezone || "Asia/Phnom_Penh"), reason: "" }),
    [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const usernameChanged = form.username.trim().toLowerCase() !== String(o.username).toLowerCase();
  return (
    <Card>
      {!editing ? (
        <>
          <dl className="admin-dl">
            <Row k="Internal user ID" v={o.id} />
            <Row k="Full name" v={o.full_name} />
            <Row k="Username" v={o.username} />
            <Row k="Role" v={tr("User")} />
            <Row k="Account status" v={tr(String(o.status))} />
            {o.status_reason && <Row k="Status reason" v={o.status_reason} />}
            <Row k="Phone (optional)" v={o.phone_masked} />
            <Row k="Language" v={o.language === "km" ? "ភាសាខ្មែរ" : "English"} />
            <Row k="Currency" v={o.currency} />
            <Row k="Time zone" v={o.timezone} />
            <Row k="Registered" v={when(o.created_at)} />
            <Row k="Last updated" v={when(o.updated_at)} />
            <Row k="Last login" v={when(o.last_login)} />
            <Row k="Last activity" v={when(o.last_activity)} />
          </dl>
          {o.status !== "DELETED" && (
            <button className="primary" onClick={() => setEditing(true)}>
              {tr("Edit profile")}
            </button>
          )}
        </>
      ) : (
        <form
          className="form"
          onSubmit={async (e) => {
            e.preventDefault();
            setBusy(true);
            setError("");
            try {
              await stepUp(() =>
                api(`/admin/users/${id}`, "PATCH", {
                  full_name: form.full_name,
                  username: form.username,
                  language: form.language,
                  timezone: form.timezone,
                  reason: form.reason || null,
                  version: o.version,
                }),
              );
              await client.invalidateQueries();
              useUI.getState().notify("Profile updated");
              setEditing(false);
            } catch (ex) {
              setError((ex as Error).message);
            } finally {
              setBusy(false);
            }
          }}
        >
          <p className="auth-lead">{tr("Only these fields can be changed. Role, password, Telegram identity and financial data are never editable.")}</p>
          <label>{tr("Full name")}<input value={form.full_name} maxLength={100} onChange={(e) => setForm({ ...form, full_name: e.target.value })} /></label>
          <label>{tr("Username")}<input value={form.username} maxLength={32} onChange={(e) => setForm({ ...form, username: e.target.value })} /></label>
          <label>
            {tr("Language")}
            <select value={form.language} onChange={(e) => setForm({ ...form, language: e.target.value })}>
              <option value="en">{tr("English")}</option>
              <option value="km">ខ្មែរ</option>
            </select>
          </label>
          <label>{tr("Time zone")}<input value={form.timezone} onChange={(e) => setForm({ ...form, timezone: e.target.value })} /></label>
          {usernameChanged && (
            <label>
              {tr("Reason (required for a username change; the user is told on Telegram)")}
              <input value={form.reason} maxLength={300} onChange={(e) => setForm({ ...form, reason: e.target.value })} />
            </label>
          )}
          {error && <div className="error" role="alert">{error}</div>}
          <div className="row">
            <button type="button" className="secondary" onClick={() => setEditing(false)} disabled={busy}>{tr("Cancel")}</button>
            <button className="primary" disabled={busy || (usernameChanged && form.reason.trim().length < 3)}>{busy ? tr("Saving…") : tr("Save changes")}</button>
          </div>
        </form>
      )}
    </Card>
  );
}

function TelegramTab({ t }: { t: Datum & { notifications?: Datum } }) {
  return (
    <Card>
      <dl className="admin-dl">
        <Row k="Connection" v={t.connected ? tr("Connected") : tr("Not connected")} />
        <Row k="Telegram username" v={t.telegram_username ? "@" + t.telegram_username : null} />
        <Row k="Telegram user ID" v={t.telegram_user_id_masked} />
        <Row k="Chat ID" v={t.chat_id_masked} />
        <Row k="Connected" v={when(t.linked_at)} />
        <Row k="Verified" v={when(t.verified_at)} />
        <Row k="Last interaction" v={when(t.last_interaction)} />
        <Row k="Phone shared" v={t.phone_shared ? tr("Yes, ") + when(t.phone_shared_at) : tr("No")} />
        {Object.entries(t.notifications || {}).map(([k, v]) => (
          <Row key={k} k={k.replace(/_/g, " ")} v={v == null ? null : v ? tr("On") : tr("Off")} />
        ))}
      </dl>
      <p className="muted-note">{tr("The verified Telegram identity can't be replaced from the console.")}</p>
    </Card>
  );
}

function FinanceTab({ id }: { id: string }) {
  const s = useData<{ currencies: Datum[]; counts: Datum; monthly: Datum[]; note: string }>(`/admin/users/${id}/financial-summary`);
  if (s.error) return <ErrorBox error={s.error} retry={() => s.refetch()} />;
  if (!s.data) return <GlassSkeleton />;
  return (
    <>
      <p className="admin-note"><ReadOnly /> {tr(s.data.note)} {tr("Viewing this summary is recorded in the audit log.")}</p>
      <div className="admin-currency-grid">
        {s.data.currencies.map((c) => (
          <Card key={String(c.currency)}>
            <h3>{c.currency}</h3>
            <dl className="admin-dl">
              <Row k="Current recorded balances" v={money(c.balance, c.currency)} />
              <Row k="Wallets" v={count(c.wallets)} />
              <Row k="Income" v={money(c.income, c.currency)} />
              <Row k="Expenses" v={money(c.expenses, c.currency)} />
              <Row k="Net cash flow" v={money(c.net, c.currency)} />
              <Row k="Savings allocations" v={money(c.savings, c.currency)} />
              <Row k="Transactions" v={count(c.transactions)} />
            </dl>
          </Card>
        ))}
      </div>
      <Card>
        <h3>{tr("Counts")}</h3>
        <dl className="admin-dl">
          <Row k="Budgets" v={count(s.data.counts.budgets)} />
          <Row k="Saving goals" v={count(s.data.counts.saving_goals)} />
          <Row k="Wallets (all)" v={count(s.data.counts.wallets)} />
        </dl>
      </Card>
      {(["USD", "KHR"] as const).map((cur) => (
        <Card key={cur}>
          <h3>{tr("Monthly trend ·")} {cur}</h3>
          <SeriesChart kind="bar" data={s.data!.monthly.filter((m) => m.currency === cur)} x="month" series={[{ key: "income", label: "Income" }, { key: "expenses", label: "Expenses" }]} />
        </Card>
      ))}
    </>
  );
}

function SecurityTab({ id, s, user, onAction }: { id: string; s: Datum; user: Datum; onAction: (a: UserAction) => void }) {
  const sessions = useData<Datum[]>(`/admin/users/${id}/sessions`),
    reset = useData<Datum>(`/admin/users/${id}/password-reset-status`);
  const as = { ...user, full_name: user.full_name, username: user.username, status: user.status, id };
  return (
    <>
      <Card>
        <dl className="admin-dl">
          <Row k="Password configured" v={s.password_configured ? tr("Yes") : tr("No")} />
          <Row k="Password last changed" v={when(s.password_changed_at)} />
          <Row k="Last successful login" v={when(s.last_login)} />
          <Row k="Recent failed logins" v={count(s.failed_logins)} />
          <Row k="Temporarily restricted until" v={s.locked_until ? when(s.locked_until) : "Not restricted"} />
          <Row k="Active sessions" v={count(s.active_sessions)} />
          <Row k="Telegram recovery" v={s.telegram_recovery_available ? "Available" : "Unavailable"} />
          <Row k="Last reset request" v={reset.data ? reset.data.status + (reset.data.created_at ? " · " + when(reset.data.created_at) : "") : "…"} />
        </dl>
        <div className="row wrap">
          {user.status === "ACTIVE" && <button className="secondary" onClick={() => onAction({ kind: "reset", user: as })}>{tr("Request password reset")}</button>}
          {user.status !== "DELETED" && <button className="secondary" onClick={() => onAction({ kind: "sessions", user: as })}>{tr("Revoke all sessions")}</button>}
          {user.status === "ACTIVE" && <button className="danger" onClick={() => onAction({ kind: "suspend", user: as })}>{tr("Suspend account")}</button>}
          {user.status === "SUSPENDED" && <button className="primary" onClick={() => onAction({ kind: "activate", user: as })}>{tr("Reactivate account")}</button>}
          {user.status !== "DELETED" ? (
            <button className="danger" onClick={() => onAction({ kind: "delete", user: as })}>{tr("Delete account")}</button>
          ) : (
            <button className="primary" onClick={() => onAction({ kind: "restore", user: as })}>{tr("Restore account")}</button>
          )}
        </div>
      </Card>
      <Card>
        <h3>{tr("Sessions")}</h3>
        {sessions.isLoading ? <GlassSkeleton /> : !sessions.data?.length ? <Empty title={tr("No sessions")}>{tr("The user hasn't signed in.")}</Empty> : (
          <div className="table-scroll">
            <table className="admin-table">
              <thead><tr><th>{tr("Device")}</th><th>{tr("Started")}</th><th>{tr("Last activity")}</th><th>{tr("Status")}</th><th aria-label={tr("Revoke")} /></tr></thead>
              <tbody>
                {sessions.data.map((x) => (
                  <tr key={String(x.ref)}>
                    <td>{x.device}{x.remembered ? " · remembered" : ""}</td>
                    <td>{when(x.created_at)}</td>
                    <td>{when(x.last_activity)}</td>
                    <td><StatusPill status={String(x.status)} /></td>
                    <td>{x.status === "ACTIVE" && <RevokeOne id={id} sessionRef={String(x.ref)} />}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </>
  );
}

function RevokeOne({ id, sessionRef }: { id: string; sessionRef: string }) {
  const client = useQueryClient(),
    stepUp = useStepUp();
  const [busy, setBusy] = useState(false);
  return (
    <button
      className="text-button"
      disabled={busy}
      onClick={async () => {
        const reason = window.prompt("Reason for ending this session (required)")?.trim();
        if (!reason || reason.length < 3) return;
        setBusy(true);
        try {
          await stepUp(() => api(`/admin/users/${id}/sessions/${sessionRef}/revoke`, "POST", { reason }));
          await client.invalidateQueries();
          useUI.getState().notify("Session ended");
        } catch (e) {
          useUI.getState().notify((e as Error).message);
        } finally {
          setBusy(false);
        }
      }}
    >
      {tr("Revoke")}
    </button>
  );
}

function ActivityTab({ id }: { id: string }) {
  const [page, setPage] = useState(0);
  const a = useData<{ content: Datum[]; page: number; total_pages: number; total_elements: number }>(`/admin/users/${id}/activity` + qs({ page, size: 20 }));
  if (a.error) return <ErrorBox error={a.error} retry={() => a.refetch()} />;
  if (!a.data) return <GlassSkeleton />;
  return (
    <Card>
      {!a.data.content.length ? <Empty title={tr("No activity yet")}>{tr("Account and security events appear here.")}</Empty> : (
        <ul className="admin-list">
          {a.data.content.map((e, i) => (
            <li key={i}>
              <span>
                <strong>{tr(String(e.action).toLowerCase().replace(/_/g, " "))}</strong>
                <small>{e.source === "ADMIN" ? tr("Administrator") : tr("User")} · {when(e.at)}{e.reason ? " · " + e.reason : ""}</small>
              </span>
            </li>
          ))}
        </ul>
      )}
      <Pager page={a.data.page} pages={a.data.total_pages} total={a.data.total_elements} onPage={setPage} />
    </Card>
  );
}
