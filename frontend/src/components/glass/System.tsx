import { useTranslation } from "react-i18next";
import { tr } from "../../i18n/core";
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
import { useAppearance, watchSystem } from "../../themes/appearance";
import { Mascot, type MascotName } from "../theme/Illustrations";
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
  mascot,
}: {
  title?: string;
  children?: ReactNode;
  /** RetroPop mascot for this empty state (decorative; Glacier keeps the icon). */
  mascot?: MascotName;
}) {
  return (
    <div className={"empty" + (mascot ? " has-mascot" : "")}>
      {mascot && <Mascot name={mascot} size={96} className="empty-mascot" />}
      <Inbox size={25} className="empty-icon" aria-hidden="true" />
      <strong>{tr(title)}</strong>
      {children && <small>{children}</small>}
    </div>
  );
}
export function GlassSkeleton() {
  return (
    <div className="skeleton" role="status" aria-label={tr("Loading")}>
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
      {error?.message || tr("Unable to load your records.")}
      {retry && <button onClick={retry}>{tr("Retry")}</button>}
    </div>
  );
}
/** Light / dark / system switch (saved to the account when signed in). */
export function ThemeSwitch() {
  const mode = useAppearance((s) => s.settings.appearance_mode),
    update = useAppearance((s) => s.update);
  return (
    <div className="theme-switch" role="group" aria-label={tr("Appearance")}>
      {(
        [
          ["LIGHT", "light", Sun],
          ["DARK", "dark", Moon],
          ["SYSTEM", "system", Monitor],
        ] as const
      ).map(([v, name, I]) => (
        <button
          key={v}
          title={tr(name + " theme")}
          aria-label={tr(name + " theme")}
          aria-pressed={mode === v}
          onClick={() => update({ appearance_mode: v })}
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
      {tr(message)}
    </div>
  );
}
export function Feedback() {
  useTranslation();
  const [online, setOnline] = useState(navigator.onLine);
  const toast = useUI((s) => s.toast),
    saveError = useAppearance((s) => s.error);
  useEffect(() => {
    const update = () => setOnline(navigator.onLine);
    window.addEventListener("online", update);
    window.addEventListener("offline", update);
    const stop = watchSystem();
    return () => {
      window.removeEventListener("online", update);
      window.removeEventListener("offline", update);
      stop();
    };
  }, []);
  useEffect(() => {
    if (saveError) useUI.getState().notify(saveError);
  }, [saveError]);
  return (
    <>
      {!online && (
        <div className="offline">
          <WifiOff size={16} /> {tr("Offline · Reconnect to access financial records")}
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
