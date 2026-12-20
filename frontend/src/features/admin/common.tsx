import { shortDate } from "../../utils/format";
import { tr, locale } from "../../i18n/core";
import { createContext, useContext, useRef, useState, type ReactNode } from "react";
import { Lock, ShieldCheck } from "lucide-react";
import { api, ApiError } from "../../services/api";
import { GlassModal } from "../../components/ui/dialog";
import { OtpInput } from "../auth/parts";
import { localToday } from "../../utils/format";

// ------------------------------------------------------------------ step-up verification

type Runner = <T>(work: () => Promise<T>) => Promise<T>;
const StepUpContext = createContext<Runner>((w) => w());

/** Wraps admin actions: STEP_UP_REQUIRED opens the Telegram-code prompt, then retries once. */
export function StepUpProvider({ children }: { children: ReactNode }) {
  const [open, setOpen] = useState(false),
    [code, setCode] = useState(""),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  const pending = useRef<{ resolve: () => void; reject: (e: unknown) => void } | null>(null);
  const ask = () =>
    new Promise<void>((resolve, reject) => {
      pending.current = { resolve, reject };
      setCode("");
      setError("");
      setOpen(true);
      api("/admin/step-up/send", "POST").catch((e) => setError((e as Error).message));
    });
  const run: Runner = async (work) => {
    try {
      return await work();
    } catch (e) {
      if (e instanceof ApiError && e.code === "STEP_UP_REQUIRED") {
        await ask();
        return work();
      }
      throw e;
    }
  };
  const close = () => {
    setOpen(false);
    pending.current?.reject(new Error("Verification cancelled."));
    pending.current = null;
  };
  return (
    <StepUpContext.Provider value={run}>
      {children}
      {open && (
        <GlassModal title={tr("Confirm it's you")} onClose={close}>
          <form
            className="form"
            onSubmit={async (e) => {
              e.preventDefault();
              if (!/^\d{6}$/.test(code)) return;
              setBusy(true);
              setError("");
              try {
                await api("/admin/step-up/verify", "POST", { code });
                setOpen(false);
                pending.current?.resolve();
                pending.current = null;
              } catch (ex) {
                setError((ex as Error).message);
              } finally {
                setBusy(false);
              }
            }}
          >
            <p className="auth-lead">
              <ShieldCheck size={15} /> {tr("Sensitive action. Enter the 6-digit code we sent to your Telegram.")}
            </p>
            <OtpInput value={code} onChange={setCode} disabled={busy} />
            {error && <div className="error" role="alert">{error}</div>}
            <button className="primary" disabled={busy || !/^\d{6}$/.test(code)}>
              {busy ? tr("Verifying…") : tr("Verify")}
            </button>
          </form>
        </GlassModal>
      )}
    </StepUpContext.Provider>
  );
}
export const useStepUp = () => useContext(StepUpContext);

// ------------------------------------------------------------------ confirmation dialog

export function ConfirmDialog({
  title,
  children,
  confirmLabel,
  danger,
  typeToConfirm,
  onConfirm,
  onClose,
}: {
  title: string;
  children: ReactNode;
  confirmLabel: string;
  danger?: boolean;
  typeToConfirm?: string;
  onConfirm: (reason: string, typed: string) => Promise<void>;
  onClose: () => void;
}) {
  const [reason, setReason] = useState(""),
    [typed, setTyped] = useState(""),
    [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const ready = reason.trim().length >= 3 && (!typeToConfirm || typed.trim().toLowerCase() === typeToConfirm.toLowerCase());
  return (
    <GlassModal title={title} onClose={() => !busy && onClose()}>
      <form
        className="form"
        onSubmit={async (e) => {
          e.preventDefault();
          if (!ready || busy) return;
          setBusy(true);
          setError("");
          try {
            await onConfirm(reason.trim(), typed.trim());
            onClose();
          } catch (ex) {
            setError((ex as Error).message);
          } finally {
            setBusy(false);
          }
        }}
      >
        <div className="confirm-body">{children}</div>
        <label>
          {tr("Reason (required)")}
          <textarea rows={2} maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} />
        </label>
        {typeToConfirm && (
          <label>
            {tr("Type")} <strong>{typeToConfirm}</strong> {tr("to confirm")}
            <input autoComplete="off" value={typed} onChange={(e) => setTyped(e.target.value)} />
          </label>
        )}
        {error && <div className="error" role="alert">{error}</div>}
        <div className="row">
          <button type="button" className="secondary" disabled={busy} onClick={onClose}>
            {tr("Cancel")}
          </button>
          <button className={danger ? "danger" : "primary"} disabled={!ready || busy}>
            {busy ? tr("Working…") : confirmLabel}
          </button>
        </div>
      </form>
    </GlassModal>
  );
}

// ------------------------------------------------------------------ small building blocks

export function StatusPill({ status }: { status?: string | null }) {
  const s = String(status || "UNKNOWN");
  return <span className={"status-pill status-" + s.toLowerCase()}>{tr(s.charAt(0) + s.slice(1).toLowerCase())}</span>;
}

export function ReadOnly() {
  return (
    <span className="read-only-badge" title={tr("Administrators can view but never change financial records")}>
      <Lock size={12} /> {tr("Read-only")}
    </span>
  );
}

export function Kpi({ label, value, hint }: { label: string; value: ReactNode; hint?: ReactNode }) {
  return (
    <div className="card admin-kpi">
      <span>{label}</span>
      <strong>{value}</strong>
      {hint && <small>{hint}</small>}
    </div>
  );
}

function adminDate(value: unknown, withTime: boolean) {
  if (!value) return "—";
  const date = new Date(String(value));
  const timeZone = "Asia/Phnom_Penh";
  if (locale() === "km-KH") {
    const day = date.toLocaleDateString("sv-SE", {timeZone});
    const time = date.toLocaleTimeString("en-GB", {timeZone, timeStyle: "short"});
    return shortDate(day) + (withTime ? " " + time : "");
  }
  return date.toLocaleString("en-GB", {timeZone, dateStyle: "medium", timeStyle: withTime ? "short" : undefined});
}
export const when = (v: unknown) => adminDate(v, true);
export const day = (v: unknown) => adminDate(v, false);
export const count = (v: unknown) => (v == null ? "—" : Number(v).toLocaleString("en-US"));
export { initialsOf as initials } from "../../components/ui/avatar";

export type Period = { preset: string; from: string; to: string };
const iso = (d: Date) => d.toISOString().slice(0, 10);

/** Reporting period presets in the Asia/Phnom_Penh reporting zone. */
export function period(preset: string, custom?: { from: string; to: string }): Period {
  const today = localToday("Asia/Phnom_Penh");
  const t = new Date(today + "T00:00:00Z");
  const back = (n: number) => iso(new Date(t.getTime() - n * 86400000));
  switch (preset) {
    case "today":
      return { preset, from: today, to: today };
    case "7d":
      return { preset, from: back(6), to: today };
    case "30d":
      return { preset, from: back(29), to: today };
    case "last-month": {
      const first = new Date(Date.UTC(t.getUTCFullYear(), t.getUTCMonth() - 1, 1));
      const last = new Date(Date.UTC(t.getUTCFullYear(), t.getUTCMonth(), 0));
      return { preset, from: iso(first), to: iso(last) };
    }
    case "year":
      return { preset, from: today.slice(0, 4) + "-01-01", to: today };
    case "custom":
      return { preset, from: custom?.from || today, to: custom?.to || today };
    default:
      return { preset: "month", from: today.slice(0, 8) + "01", to: today };
  }
}

export function PeriodPicker({ value, onChange }: { value: Period; onChange: (p: Period) => void }) {
  return (
    <div className="admin-filters">
      <select aria-label={tr("Period")} value={value.preset} onChange={(e) => onChange(period(e.target.value, value))}>
        <option value="today">{tr("Today")}</option>
        <option value="7d">{tr("Last 7 days")}</option>
        <option value="30d">{tr("Last 30 days")}</option>
        <option value="month">{tr("This month")}</option>
        <option value="last-month">{tr("Last month")}</option>
        <option value="year">{tr("This year")}</option>
        <option value="custom">{tr("Custom range")}</option>
      </select>
      {value.preset === "custom" && (
        <>
          <input aria-label={tr("From")} type="date" value={value.from} onChange={(e) => onChange({ ...value, from: e.target.value })} />
          <input aria-label={tr("To")} type="date" value={value.to} onChange={(e) => onChange({ ...value, to: e.target.value })} />
        </>
      )}
    </div>
  );
}

export function Pager({
  page,
  pages,
  total,
  onPage,
}: {
  page: number;
  pages: number;
  total: number;
  onPage: (p: number) => void;
}) {
  return (
    <div className="pager">
      <span>{count(total)} {tr("total")}</span>
      <button className="secondary" disabled={page <= 0} onClick={() => onPage(page - 1)}>
        {tr("Previous")}
      </button>
      <span>
        {tr("Page")} {pages === 0 ? 0 : page + 1} {tr("of")} {pages}
      </span>
      <button className="secondary" disabled={page + 1 >= pages} onClick={() => onPage(page + 1)}>
        {tr("Next")}
      </button>
    </div>
  );
}

export const qs = (o: Record<string, unknown>) =>
  "?" +
  Object.entries(o)
    .filter(([, v]) => v !== "" && v != null)
    .map(([k, v]) => k + "=" + encodeURIComponent(String(v)))
    .join("&");
