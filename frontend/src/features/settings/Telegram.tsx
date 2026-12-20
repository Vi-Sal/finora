import { tr } from "../../i18n/core";
import { useEffect, useMemo, useState } from "react";
import { Send, ShieldCheck, Bell, CheckCircle2, Clock3 } from "lucide-react";
import qrcode from "qrcode-generator";
import { useQueryClient } from "@tanstack/react-query";
import { api, useData, useSave } from "../../services/api";
import { Card, Busy, ErrorBox } from "../../components/glass/System";
import { useUI } from "../../stores/ui";
import type { Datum } from "../../types";

type Status = {
  configured: boolean;
  problem: string | null;
  bot_username: string;
  bot_url: string;
  status:
    | "NOT_CONNECTED"
    | "WAITING"
    | "PENDING"
    | "CONNECTED"
    | "DISCONNECTED"
    | "EXPIRED"
    | "BLOCKED";
  account?: Datum;
  link?: Datum;
};

const PERMISSIONS: [string, string][] = [
  ["RECORD_TRANSACTIONS", "Record income and expenses"],
  ["VIEW_SUMMARIES", "View financial summaries and reports"],
  ["VIEW_BALANCES", "View wallet balances"],
  ["VIEW_HISTORY", "View transaction history"],
  ["VIEW_GOALS", "View saving goals"],
  ["VIEW_BUDGETS", "View budgets"],
  ["RECEIVE_NOTIFICATIONS", "Receive alerts (budgets, bills, goals)"],
  ["RECEIVE_REPORTS", "Receive scheduled summaries"],
  ["TRANSFERS", "Record wallet transfers"],
  ["MANAGE_SAVINGS", "Add or release saving contributions"],
  ["DELETE_TRANSACTIONS", "Delete transactions"],
  ["MANAGE_RECURRING", "Skip recurring payments"],
];
const UNAVAILABLE: [string, string][] = [
  ["RECEIPT_OCR", "Receipt recognition"],
  ["VOICE", "Voice entry"],
  ["AI_ASSISTANT", "AI assistant"],
  ["MINI_APP", "Telegram Mini App"],
];
const STATUS_LABEL: Record<Status["status"], string> = {
  NOT_CONNECTED: "Not connected",
  WAITING: "Waiting for Telegram",
  PENDING: "Approval needed",
  CONNECTED: "Connected",
  DISCONNECTED: "Disconnected",
  EXPIRED: "Link expired",
  BLOCKED: "Bot blocked in Telegram",
};

function Countdown({ until }: { until: string }) {
  const [now, setNow] = useState(Date.now());
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(t);
  }, []);
  const left = Math.max(0, Math.floor((new Date(until).getTime() - now) / 1000));
  return (
    <span className="pill">
      <Clock3 size={13} /> {Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}
    </span>
  );
}

function Qr({ value }: { value: string }) {
  const svg = useMemo(() => {
    const q = qrcode(0, "M");
    q.addData(value);
    q.make();
    return q.createSvgTag({ cellSize: 4, margin: 2, scalable: true });
  }, [value]);
  return (
    <div
      className="telegram-qr"
      role="img"
      aria-label={tr("QR code for the Telegram connection link")}
      dangerouslySetInnerHTML={{ __html: svg }}
    />
  );
}

export function TelegramCard() {
  const client = useQueryClient();
  const status = useData<Status>("/integrations/telegram/status");
  const [deep, setDeep] = useState<{ deep_link: string; expires_at: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const s = status.data;
  const waiting = s?.status === "WAITING" || s?.status === "PENDING";
  // Poll while Telegram is expected to answer.
  useEffect(() => {
    if (!waiting) return;
    const t = setInterval(() => status.refetch(), 3000);
    return () => clearInterval(t);
  }, [waiting]);
  useEffect(() => {
    if (new URLSearchParams(location.search).get("connect") === "telegram")
      document.getElementById("telegram")?.scrollIntoView({ behavior: "smooth" });
  }, []);
  const run = async (path: string, method = "POST", ok?: string) => {
    setBusy(true);
    try {
      const r = await api<Datum>("/integrations/telegram" + path, method);
      if (path === "/link" && method === "POST")
        setDeep(r as unknown as { deep_link: string; expires_at: string });
      else setDeep(null);
      if (ok) useUI.getState().notify(ok);
      await client.invalidateQueries({ queryKey: ["/integrations/telegram/status"] });
    } catch (e) {
      useUI.getState().notify((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  return (
    <Card className="telegram-card">
      <div className="card-head" id="telegram">
        <div className="telegram-brand">
          <span className="telegram-logo" aria-hidden>
            <Send size={18} />
          </span>
          <img src="/brand/icon.svg" alt="" width={32} height={32} />
          <div>
            <h2>Telegram</h2>
            <small>{tr("Record and check your finances from Finora Bot.")}</small>
          </div>
        </div>
        {s && (
          <span className={"pill status-" + s.status.toLowerCase()}>
            {tr(STATUS_LABEL[s.status])}
          </span>
        )}
      </div>
      {status.isLoading ? (
        <Busy />
      ) : status.error ? (
        <ErrorBox error={status.error} retry={() => status.refetch()} />
      ) : !s ? null : !s.configured ? (
        <p className="muted-note">
          {tr("The Telegram integration isn't configured on this server yet.")}
          {s.problem ? " " + tr(s.problem) : ""}
        </p>
      ) : s.status === "CONNECTED" || s.status === "BLOCKED" ? (
        <Connected status={s} busy={busy} run={run} />
      ) : s.status === "PENDING" ? (
        <div className="telegram-pending">
          <p>
            <ShieldCheck size={16} /> {tr("Telegram account")}{" "}
            <b>
              {String(s.link?.pending_first_name || "")}
              {s.link?.pending_username ? " (@" + s.link.pending_username + ")" : ""}
            </b>{" "}
            {tr("wants to connect to your Finora account.")}
          </p>
          {s.link?.approval_expires_at && <Countdown until={String(s.link.approval_expires_at)} />}
          <div className="actions">
            <button className="primary" disabled={busy} onClick={() => run("/link/approve", "POST", "Telegram connected")}>
              <CheckCircle2 size={15} /> {tr("Approve connection")}
            </button>
            <button className="secondary" disabled={busy} onClick={() => run("/link/reject", "POST", "Connection declined")}>
              {tr("Decline")}
            </button>
          </div>
        </div>
      ) : deep && s.status === "WAITING" ? (
        <div className="telegram-link">
          <Qr value={deep.deep_link} />
          <div>
            <p>
              {tr("Open")} <b>@{s.bot_username}</b> {tr("and tap")} <b>{tr("Start")}</b>{tr(". Then come back here to approve.")}
            </p>
            <Countdown until={deep.expires_at} />
            <div className="actions wrap">
              <a className="primary" href={deep.deep_link} target="_blank" rel="noreferrer">
                <Send size={15} /> {tr("Open Telegram")}
              </a>
              <button className="secondary" disabled={busy} onClick={() => run("/link/reject", "POST")}>
                {tr("Cancel")}
              </button>
            </div>
          </div>
        </div>
      ) : (
        <div>
          <p>
            {tr("Connect")} <b>@{s.bot_username}</b> {tr("to record expenses like")} <code>{tr("Lunch $3.50")}</code> {tr("or")}{" "}
            <code>បាយ 12000 រៀល</code> {tr("straight from Telegram. Every entry asks for your confirmation.")}
          </p>
          <p className="auth-lead">
            {tr("Telegram is connected and verified when you create or upgrade your Finora account. Connecting a different Telegram account isn't available yet.")}
          </p>
        </div>
      )}
    </Card>
  );
}

function Connected({
  status,
  busy,
  run,
}: {
  status: Status;
  busy: boolean;
  run: (path: string, method?: string, ok?: string) => Promise<void>;
}) {
  const a = status.account || {};
  const perms = useData<Record<string, boolean>>("/integrations/telegram/permissions");
  const prefs = useData<Datum>("/integrations/telegram/preferences");
  const wallets = useData<Datum[]>("/wallets");
  const activity = useData<Datum>("/integrations/telegram/activity");
  const save = useSave();
  const patch = (path: string, body: Record<string, unknown>) =>
    save.mutate({ path: "/integrations/telegram" + path, method: "PATCH", body });
  const p = prefs.data || {};
  const toggle = (key: string, label: string) => (
    <label className="check" key={key}>
      <input type="checkbox" checked={Boolean(p[key])} onChange={(e) => patch("/preferences", { [key]: e.target.checked })} /> {tr(label)}
    </label>
  );
  return (
    <>
      <dl>
        <div>
          <dt>{tr("Telegram account")}</dt>
          <dd>
            {String(a.first_name || "")}
            {a.telegram_username ? " · @" + a.telegram_username : ""}
          </dd>
        </div>
        <div>
          <dt>{tr("Connected")}</dt>
          <dd>{a.linked_at ? new Date(String(a.linked_at)).toLocaleString() : "—"}</dd>
        </div>
        <div>
          <dt>{tr("Last active")}</dt>
          <dd>{a.last_active_at ? new Date(String(a.last_active_at)).toLocaleString() : "—"}</dd>
        </div>
        <div>
          <dt>{tr("Telegram entries (30 days)")}</dt>
          <dd>{String(activity.data?.transactions_30d ?? "—")}</dd>
        </div>
      </dl>
      {status.status === "BLOCKED" && (
        <p className="error">{tr("The bot is blocked in Telegram. Unblock @")}{status.bot_username} {tr("to receive messages again.")}</p>
      )}
      <div className="actions wrap">
        <a className="secondary" href={status.bot_url} target="_blank" rel="noreferrer">
          <Send size={15} /> {tr("Open bot")}
        </a>
        <button className="secondary" disabled={busy} onClick={() => run("/test-notification", "POST", "Test message sent")}>
          <Bell size={15} /> {tr("Send test message")}
        </button>
        <small className="auth-lead">
          {tr("🔒 Telegram is your verified sign-in recovery channel, so it stays connected.")}
        </small>
      </div>
      <h3>{tr("What Telegram may do")}</h3>
      {perms.isLoading ? (
        <Busy />
      ) : (
        <div className="telegram-grid">
          {PERMISSIONS.map(([key, label]) => (
            <label className="check" key={key}>
              <input
                type="checkbox"
                checked={Boolean(perms.data?.[key])}
                onChange={(e) => patch("/permissions", { [key]: e.target.checked })}
              />{" "}
              {tr(label)}
            </label>
          ))}
          {UNAVAILABLE.map(([key, label]) => (
            <label className="check disabled" key={key} title={tr("Not available yet")}>
              <input type="checkbox" disabled checked={false} readOnly /> {tr(label)} {tr("· not available yet")}
            </label>
          ))}
        </div>
      )}
      <h3>{tr("Telegram preferences")}</h3>
      {prefs.isLoading ? (
        <Busy />
      ) : (
        <div className="form telegram-prefs">
          <div className="pair">
            <label>
              {tr("Language")}
              <select value={String(p.language || "en")} onChange={(e) => patch("/preferences", { language: e.target.value })}>
                <option value="en">{tr("English")}</option>
                <option value="km">{tr("ខ្មែរ (Khmer)")}</option>
              </select>
            </label>
            <label>
              {tr("Default expense wallet")}
              <select
                value={String(p.default_expense_wallet_id || "")}
                onChange={(e) => patch("/preferences", { default_expense_wallet_id: e.target.value || null })}
              >
                <option value="">{tr("Finora default")}</option>
                {wallets.data?.filter((w) => !w.archived).map((w) => (
                  <option key={String(w.id)} value={String(w.id)}>
                    {w.name} · {w.currency}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {tr("Default income wallet")}
              <select
                value={String(p.default_income_wallet_id || "")}
                onChange={(e) => patch("/preferences", { default_income_wallet_id: e.target.value || null })}
              >
                <option value="">{tr("Finora default")}</option>
                {wallets.data?.filter((w) => !w.archived).map((w) => (
                  <option key={String(w.id)} value={String(w.id)}>
                    {w.name} · {w.currency}
                  </option>
                ))}
              </select>
            </label>
          </div>
          {toggle("privacy_mode", "Privacy mode: hide balances and totals in Telegram")}
          {toggle("budget_alerts", "Budget warnings")}
          {toggle("bill_reminders", "Bill and salary reminders")}
          {toggle("saving_reminders", "Saving reminders")}
          <div className="pair">
            {toggle("daily_summary_enabled", "Daily summary")}
            <label>
              {tr("at")}
              <input type="time" value={String(p.daily_summary_time || "21:00")} onChange={(e) => patch("/preferences", { daily_summary_time: e.target.value })} />
            </label>
          </div>
          <div className="pair">
            {toggle("weekly_summary_enabled", "Weekly report")}
            <label>
              {tr("on")}
              <select value={String(p.weekly_summary_day || 7)} onChange={(e) => patch("/preferences", { weekly_summary_day: Number(e.target.value) })}>
                {["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"].map((d, i) => (
                  <option key={tr(d)} value={i + 1}>
                    {tr(d)}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {tr("at")}
              <input type="time" value={String(p.weekly_summary_time || "20:00")} onChange={(e) => patch("/preferences", { weekly_summary_time: e.target.value })} />
            </label>
          </div>
          {toggle("monthly_summary_enabled", "Monthly report on the 1st")}
          <div className="pair">
            <label>
              {tr("Quiet hours from")}
              <input type="time" value={String(p.quiet_start || "")} onChange={(e) => patch("/preferences", { quiet_start: e.target.value || null })} />
            </label>
            <label>
              {tr("until")}
              <input type="time" value={String(p.quiet_end || "")} onChange={(e) => patch("/preferences", { quiet_end: e.target.value || null })} />
            </label>
          </div>
          <small>
            {tr("Scheduled summaries also need “Receive scheduled summaries” above. Telegram chats are not end-to-end encrypted, and delivered messages stay in your chat history.")}
          </small>
        </div>
      )}
    </>
  );
}
