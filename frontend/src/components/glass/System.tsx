import { GlassCard } from "./Controls";
import { useEffect, useState, type ReactNode } from "react";
import {
  AlertCircle,
  Inbox,
  Monitor,
  Sun,
  Moon,
  WifiOff,
  Check,
} from "lucide-react";
import { useUI } from "../../stores/ui";
import type { Theme } from "../../types";
export function Card({
  children,
  className = "",
}: {
  children: ReactNode;
  className?: string;
}) {
  return <GlassCard className={className}>{children}</GlassCard>;
}
export function Empty({
  title = "No records yet",
  children,
}: {
  title?: string;
  children?: ReactNode;
}) {
  return (
    <div className="empty">
      <Inbox size={25} />
      <strong>{title}</strong>
      {children && <small>{children}</small>}
    </div>
  );
}
export function GlassSkeleton() {
  return (
    <div className="skeleton" role="status" aria-label="Loading">
      <i />
      <i />
      <i />
    </div>
  );
}
export function ErrorBox({
  error,
  retry,
}: {
  error: Error | null;
  retry?: () => void;
}) {
  return (
    <div className="error" role="alert">
      <AlertCircle size={17} />
      {error?.message || "Unable to load your records."}
      {retry && <button onClick={retry}>Retry</button>}
    </div>
  );
}
export function ThemeSwitch({ save }: { save?: (t: Theme) => void }) {
  const { theme, setTheme } = useUI();
  return (
    <div className="theme-switch" aria-label="Appearance">
      {(
        [
          ["light", Sun],
          ["dark", Moon],
          ["system", Monitor],
        ] as const
      ).map(([v, I]) => (
        <button
          key={v}
          title={v + " theme"}
          aria-label={v + " theme"}
          aria-pressed={theme === v}
          onClick={() => {
            setTheme(v);
            save?.(v);
          }}
        >
          <I size={16} />
        </button>
      ))}
    </div>
  );
}
export const Busy = GlassSkeleton;
export function GlassToast({ message }: { message: string }) {
  return (
    <div className="toast" role="status">
      <Check size={17} />
      {message}
    </div>
  );
}
export function Feedback() {
  const [online, setOnline] = useState(navigator.onLine);
  const { theme, setTheme, toast } = useUI();
  useEffect(() => {
    const update = () => setOnline(navigator.onLine),
      m = matchMedia("(prefers-color-scheme: dark)"),
      refresh = () => {
        if (theme === "system") setTheme(theme);
      };
    window.addEventListener("online", update);
    window.addEventListener("offline", update);
    m.addEventListener("change", refresh);
    return () => {
      window.removeEventListener("online", update);
      window.removeEventListener("offline", update);
      m.removeEventListener("change", refresh);
    };
  }, [theme, setTheme]);
  return (
    <>
      {!online && (
        <div className="offline">
          <WifiOff size={16} /> Offline · Reconnect to access financial records
        </div>
      )}
      {toast && <GlassToast message={toast} />}
    </>
  );
}
export function Brand() {
  return (
    <span className="brand">
      <img src="/brand/icon.svg" alt="" />
      Finora<span className="brand-dot">.</span>
    </span>
  );
}
