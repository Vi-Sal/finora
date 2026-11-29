import {
  useEffect,
  useRef,
  useState,
  type ClipboardEvent,
  type KeyboardEvent,
  type ReactNode,
} from "react";
import { Link } from "react-router-dom";
import qrcode from "qrcode-generator";
import { Check, Copy, Download, Eye, EyeOff, Layers3, ShieldCheck } from "lucide-react";
import { Brand, ThemeSwitch } from "../../components/glass/System";

export const PASSWORD_MIN = 15;
export const PASSWORD_MAX = 128;
export const TELEGRAM_BOT = "FinoraPeronalFinanceBot";

/** Shared sign-in layout: glacier scene on the left, glass panel on the right. */
export function AuthShell({ children }: { children: ReactNode }) {
  return (
    <main className="login">
      <header className="login-header">
        <Brand />
        <ThemeSwitch />
      </header>
      <div className="login-stage">
        <section className="glacier-scene">
          <div className="scene-title">
            <h1>
              Your money.
              <br />
              Your goals.
              <br />
              <em>Your future.</em>
            </h1>
          </div>
        </section>
        <section className="login-content">
          {children}
          <Link to="/demo" className="demo-link">
            <Layers3 size={16} /> Explore demo
          </Link>
          <div className="login-security">
            <ShieldCheck size={16} /> Private and secure by design. Codes only
            ever arrive in your own Telegram chat.
          </div>
        </section>
      </div>
      <footer className="login-footer">
        <span>Finora Personal Finance</span>
        <span>Your financial data belongs to you.</span>
      </footer>
    </main>
  );
}

const STEPS = ["Profile", "Telegram", "Verification", "Password"];

/** Four-stage registration progress. */
export function Progress({ step }: { step: number }) {
  return (
    <ol className="auth-progress" aria-label="Registration progress">
      {STEPS.map((label, i) => (
        <li
          key={label}
          className={i < step ? "done" : i === step ? "current" : ""}
          aria-current={i === step ? "step" : undefined}
        >
          <span className="dot">{i < step ? <Check size={12} /> : i + 1}</span>
          <span className="label">{label}</span>
        </li>
      ))}
    </ol>
  );
}

/** Seconds left until an ISO time (updates every second). */
export function useCountdown(until?: string | null) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!until) return;
    const t = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(t);
  }, [until]);
  if (!until) return 0;
  return Math.max(0, Math.round((new Date(until).getTime() - now) / 1000));
}

export const clock = (s: number) =>
  `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;

/** Six single-digit boxes with paste, backspace navigation and a numeric keyboard. */
export function OtpInput({
  value,
  onChange,
  disabled,
}: {
  value: string;
  onChange: (v: string) => void;
  disabled?: boolean;
}) {
  const refs = useRef<(HTMLInputElement | null)[]>([]);
  useEffect(() => refs.current[0]?.focus(), []);
  const set = (i: number, digit: string) => {
    const chars = value.padEnd(6, " ").split("");
    chars[i] = digit || " ";
    onChange(chars.join("").replace(/\s+$/, "").replace(/ /g, ""));
  };
  const key = (i: number, e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === "Backspace" && !value[i] && i > 0) refs.current[i - 1]?.focus();
    if (e.key === "ArrowLeft" && i > 0) refs.current[i - 1]?.focus();
    if (e.key === "ArrowRight" && i < 5) refs.current[i + 1]?.focus();
  };
  const paste = (e: ClipboardEvent<HTMLInputElement>) => {
    const digits = e.clipboardData.getData("text").replace(/\D/g, "").slice(0, 6);
    if (!digits) return;
    e.preventDefault();
    onChange(digits);
    refs.current[Math.min(digits.length, 5)]?.focus();
  };
  return (
    <div className="otp" role="group" aria-label="6-digit verification code">
      {Array.from({ length: 6 }, (_, i) => (
        <input
          key={i}
          ref={(el) => {
            refs.current[i] = el;
          }}
          aria-label={`Digit ${i + 1}`}
          inputMode="numeric"
          autoComplete={i === 0 ? "one-time-code" : "off"}
          pattern="[0-9]*"
          maxLength={1}
          disabled={disabled}
          value={value[i] || ""}
          onPaste={paste}
          onKeyDown={(e) => key(i, e)}
          onChange={(e) => {
            const d = e.target.value.replace(/\D/g, "").slice(-1);
            set(i, d);
            if (d && i < 5) refs.current[i + 1]?.focus();
          }}
        />
      ))}
    </div>
  );
}

/** 0–4 estimate from length and variety (the server checks common and breached passwords). */
export function strength(p: string) {
  const length = [...p].length;
  if (length < PASSWORD_MIN) return 0;
  let score = length >= 20 ? 2 : 1;
  const kinds = [/[a-z]/, /[A-Z]/, /\d/, /[^A-Za-z0-9]/].filter((r) => r.test(p)).length;
  if (kinds >= 2) score++;
  if (length >= 24 || (kinds >= 3 && length >= 18)) score++;
  if (new Set(p).size < 6) score = 1;
  return Math.min(4, score);
}

/** Client-side password problem; empty when acceptable. Mirrors the server rules. */
export function passwordProblem(next: string, confirm: string, username = "") {
  const length = [...next].length;
  if (length < PASSWORD_MIN) return `Use at least ${PASSWORD_MIN} characters.`;
  if (length > PASSWORD_MAX) return `Use at most ${PASSWORD_MAX} characters.`;
  if (new Set(next.toLowerCase()).size < 4) return "That password is too predictable.";
  const name = username.replace(/^@/, "").toLowerCase();
  if (name && next.toLowerCase().includes(name)) return "Don't include your username.";
  if (next !== confirm) return "The passwords don't match.";
  return "";
}

/** New + confirm password with show/hide, strength meter and requirements. */
export function NewPasswordFields({
  password,
  confirm,
  onPassword,
  onConfirm,
  username,
}: {
  password: string;
  confirm: string;
  onPassword: (v: string) => void;
  onConfirm: (v: string) => void;
  username?: string;
}) {
  const [show, setShow] = useState(false);
  const score = strength(password);
  const labels = ["Too short", "Weak", "Fair", "Strong", "Very strong"];
  const length = [...password].length;
  return (
    <>
      <label>
        New password
        <span className="password-field">
          <input
            required
            type={show ? "text" : "password"}
            autoComplete="new-password"
            value={password}
            maxLength={PASSWORD_MAX * 2}
            onChange={(e) => onPassword(e.target.value)}
          />
          <button
            type="button"
            className="icon-button"
            aria-label={show ? "Hide password" : "Show password"}
            onClick={() => setShow(!show)}
          >
            {show ? <EyeOff size={16} /> : <Eye size={16} />}
          </button>
        </span>
      </label>
      <div className={`strength s${score}`} aria-live="polite">
        <span className="bar">
          <i />
        </span>
        <small>{password ? labels[score] : " "}</small>
      </div>
      <label>
        Confirm password
        <input
          required
          type={show ? "text" : "password"}
          autoComplete="new-password"
          value={confirm}
          maxLength={PASSWORD_MAX * 2}
          onChange={(e) => onConfirm(e.target.value)}
        />
      </label>
      <ul className="requirements">
        <li className={length >= PASSWORD_MIN ? "met" : ""}>
          At least {PASSWORD_MIN} characters (spaces and any language are fine)
        </li>
        <li className={length > 0 && length <= PASSWORD_MAX ? "met" : ""}>
          At most {PASSWORD_MAX} characters
        </li>
        <li className={confirm && confirm === password ? "met" : ""}>Both passwords match</li>
        <li className={username && password && !password.toLowerCase().includes(username.toLowerCase()) ? "met" : ""}>
          Doesn't contain your username
        </li>
      </ul>
      <small className="hint">
        A passphrase of a few unrelated words works well. Password managers are welcome.
      </small>
    </>
  );
}

/** Recovery codes shown once, with copy and download. */
export function RecoveryCodes({ codes, onDone }: { codes: string[]; onDone: () => void }) {
  const [saved, setSaved] = useState(false),
    [copied, setCopied] = useState(false);
  const text = `Finora recovery codes (each works once)\n\n${codes.join("\n")}\n`;
  return (
    <div className="recovery">
      <p>
        Save these backup codes in your password manager. Each one works once
        and lets you reset your password if you lose access to Telegram.
        <strong> They won't be shown again.</strong>
      </p>
      <ul className="recovery-codes" aria-label="Recovery codes">
        {codes.map((c) => (
          <li key={c}>
            <code>{c}</code>
          </li>
        ))}
      </ul>
      <div className="row">
        <button
          type="button"
          className="secondary"
          onClick={async () => {
            await navigator.clipboard?.writeText(text);
            setCopied(true);
          }}
        >
          <Copy size={15} /> {copied ? "Copied" : "Copy"}
        </button>
        <a
          className="secondary button"
          download="finora-recovery-codes.txt"
          href={`data:text/plain;charset=utf-8,${encodeURIComponent(text)}`}
        >
          <Download size={15} /> Download
        </a>
      </div>
      <label className="check">
        <input type="checkbox" checked={saved} onChange={(e) => setSaved(e.target.checked)} />
        I saved my recovery codes somewhere safe
      </label>
      <button className="primary wide" disabled={!saved} onClick={onDone}>
        Continue to Finora
      </button>
    </div>
  );
}

/** QR code (desktop) for a t.me deep link. */
export function Qr({ link }: { link: string }) {
  const q = qrcode(0, "M");
  q.addData(link);
  q.make();
  return (
    <div
      className="qr"
      role="img"
      aria-label="QR code to open Finora Bot"
      dangerouslySetInnerHTML={{ __html: q.createSvgTag({ cellSize: 4, margin: 2, scalable: true }) }}
    />
  );
}
