import { tr } from "../../i18n/core";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { CheckCircle2, ExternalLink, Loader2, Send, XCircle } from "lucide-react";
import { api, ApiError, resetCsrf } from "../../services/api";
import {
  NewPasswordFields,
  OtpInput,
  Progress,
  Qr,
  TELEGRAM_BOT,
  rememberAuthMode,
  clock,
  passwordProblem,
  useCountdown,
} from "./parts";

type Status = {
  kind: "REGISTRATION" | "MIGRATION";
  status: string;
  problem: string | null;
  full_name: string;
  username: string;
  telegram_username: string | null;
  awaiting_confirmation: boolean;
  phone_status: "NONE" | "REQUESTED" | "SHARED" | "SKIPPED";
  link_expires_at: string;
  expires_at: string;
  bot_username: string;
  resend_in: number;
  code_expires_at?: string;
  deep_link?: string;
};

const PROBLEMS: Record<string, string> = {
  TELEGRAM_ALREADY_REGISTERED:
    "This Telegram account already belongs to a Finora account. Sign in instead, or use Forgot password.",
  OTP_DELIVERY_FAILED:
    "We couldn't send your code through Telegram. Make sure you haven't blocked the bot, then resend the code.",
};

/** Validation shared with the server (5–32 letters, numbers, underscores; optional @). */
export function usernameProblem(raw: string) {
  const n = raw.trim().replace(/^@/, "");
  if (!n) return "Enter a username.";
  if (n.length < 5 || n.length > 32) return "Use 5 to 32 characters.";
  if (!/^[A-Za-z0-9_]+$/.test(n)) return "Use only letters, numbers and underscores.";
  return "";
}

export function nameProblem(raw: string) {
  const n = raw.trim().replace(/\s+/g, " ");
  if ([...n].length < 2 || [...n].length > 100) return "Enter your full name (2 to 100 characters).";
  if (!/^[\p{L}\p{M}' ’.-]+( [\p{L}\p{M}' ’.-]+)*$/u.test(n)) return "Use letters, spaces, apostrophes and hyphens only.";
  return "";
}

type Availability = "idle" | "checking" | "available" | "taken" | "error";

/** Debounced username availability (only for well-formed names; stale answers ignored). */
export function useAvailability(username: string) {
  const [state, setState] = useState<{ value: string; result: Availability; message?: string }>({
    value: "",
    result: "idle",
  });
  useEffect(() => {
    if (usernameProblem(username)) {
      setState({ value: username, result: "idle" });
      return;
    }
    setState({ value: username, result: "checking" });
    let live = true;
    const t = setTimeout(async () => {
      try {
        const r = await api<{ available: boolean; problem?: string }>("/auth/username/check", "POST", { username });
        if (live) setState({ value: username, result: r.available ? "available" : "taken", message: r.problem });
      } catch (e) {
        if (live) setState({ value: username, result: "error", message: (e as Error).message });
      }
    }, 450);
    return () => {
      live = false;
      clearTimeout(t);
    };
  }, [username]);
  return state.value === username ? state : { value: username, result: "checking" as Availability };
}

/**
 * Registration (new account) and account upgrade (existing account) through Telegram:
 * Profile → Telegram → Verification → Password. The server drives every transition.
 */
export default function Register({
  kind = "registration",
  initialName = "",
  initialUsername = "",
  onExit,
}: {
  kind?: "registration" | "migration";
  initialName?: string;
  initialUsername?: string;
  onExit?: () => void;
}) {
  const base = kind === "migration" ? "/auth/migration" : "/auth/register";
  const client = useQueryClient();
  const [status, setStatus] = useState<Status | null>(null),
    [link, setLink] = useState(""),
    [loaded, setLoaded] = useState(false),
    [fullName, setFullName] = useState(initialName),
    [username, setUsername] = useState(initialUsername),
    [code, setCode] = useState(""),
    [password, setPassword] = useState(""),
    [confirm, setConfirm] = useState(""),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [notice, setNotice] = useState("");
  const availability = useAvailability(username);

  const refresh = useCallback(async () => {
    try {
      setStatus(await api<Status>(`${base}/status`));
    } catch (e) {
      if (e instanceof ApiError && (e.status === 404 || e.status === 410)) setStatus(null);
    } finally {
      setLoaded(true);
    }
  }, [base]);

  useEffect(() => {
    refresh();
  }, [refresh]);

  // Poll while waiting for Telegram; paused while the tab is hidden.
  const waiting = status && ["TELEGRAM_PENDING", "TELEGRAM_CONNECTED"].includes(status.status);
  useEffect(() => {
    if (!waiting) return;
    let timer: ReturnType<typeof setInterval> | undefined;
    const start = () => {
      clearInterval(timer);
      if (document.visibilityState === "visible") timer = setInterval(refresh, 2000);
    };
    const visible = () => {
      if (document.visibilityState === "visible") refresh();
      start();
    };
    start();
    document.addEventListener("visibilitychange", visible);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", visible);
    };
  }, [waiting, refresh]);

  const run = async (work: () => Promise<void>) => {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await work();
    } catch (e) {
      setError((e as Error).message);
      if (e instanceof ApiError && e.status === 410) await refresh();
    } finally {
      setBusy(false);
    }
  };

  const step = !status || ["COMPLETED", "EXPIRED", "CANCELLED"].includes(status.status)
      ? 0
      : status.status === "OTP_PENDING"
        ? 2
        : status.status === "OTP_VERIFIED"
          ? 3
          : 1;

  // ------------------------------------------------------------------ step 1: profile
  const nameError = kind === "registration" ? nameProblem(fullName) : "";
  const userError = usernameProblem(username);
  const canConnect =
    !busy && !nameError && !userError && availability.result === "available";
  const connect = (e: FormEvent) => {
    e.preventDefault();
    if (!canConnect) return;
    run(async () => {
      const r = await api<Status>(`${base}/init`, "POST", { full_name: fullName, username });
      setLink(r.deep_link || "");
      setStatus(r);
    });
  };

  // ------------------------------------------------------------------ render
  if (!loaded)
    return (
      <div className="auth-loading">
        <Loader2 className="spin" size={22} /> {tr("Loading…")}
      </div>
    );

  return (
    <>
      <Progress step={step} />
      {step === 0 && (
        <form className="form login-form" onSubmit={connect} noValidate>
          <h2>{kind === "migration" ? tr("Upgrade your account") : tr("Create your account")}</h2>
          <p className="auth-lead">
            {kind === "migration"
              ? tr("Finora now verifies every account through Telegram. Choose your username, connect Telegram and set a new password — your wallets, transactions and goals stay exactly as they are.")
              : tr("Finora uses your Telegram account to verify it's you and to send sign-in codes.")}
          </p>
          {kind === "registration" && (
            <label>
              {tr("Full name")}
              <input
                aria-label={tr("Full name")}
                autoComplete="name"
                value={fullName}
                maxLength={100}
                aria-invalid={!!fullName && !!nameError}
                onChange={(e) => setFullName(e.target.value)}
              />
              {fullName && nameError && <small className="field-error">{tr(nameError)}</small>}
            </label>
          )}
          <label>
            {tr("Username")}
            <span className="username-field">
              <input
                aria-label={tr("Username")}
                autoComplete="username"
                autoCapitalize="none"
                spellCheck={false}
                value={username}
                maxLength={33}
                aria-invalid={!!username && (!!userError || availability.result === "taken")}
                aria-describedby="username-help"
                onChange={(e) => setUsername(e.target.value.replace(/\s|@/g, ""))}
              />
            </span>
            <small id="username-help" className={availability.result === "taken" || (username && userError) ? "field-error" : "hint"}>
              {username && userError
                ? tr(userError)
                : availability.result === "checking" && username
                  ? tr("Checking availability…")
                  : availability.result === "available"
                    ? tr("✓ Available")
                    : availability.result === "taken"
                      ? tr(availability.message || "") || tr("That username is taken.")
                      : availability.result === "error"
                        ? tr("Couldn't check the username. Try again.")
                        : tr("Choose any username — you'll use it to sign in to Finora.")}
            </small>
          </label>
          {error && (
            <div className="error" role="alert">
              {tr(error)}
            </div>
          )}
          <button className="telegram wide" disabled={!canConnect}>
            <Send size={16} /> {busy ? tr("Connecting…") : tr("Connect Telegram")}
          </button>
          {onExit && (
            <button type="button" className="text-button" onClick={onExit}>
              {kind === "migration" ? tr("Sign out") : tr("Already have an account? Sign in")}
            </button>
          )}
        </form>
      )}
      {step === 1 && status && (
        <TelegramStep
          status={status}
          link={link}
          busy={busy}
          error={tr(error)}
          onRegenerate={() =>
            run(async () => {
              const r = await api<Status>(`${base}/regenerate-link`, "POST");
              setLink(r.deep_link || "");
              setStatus(r);
            })
          }
          onResend={() =>
            run(async () => {
              setStatus(await api<Status>(`${base}/resend-otp`, "POST"));
            })
          }
          onCancel={() =>
            run(async () => {
              await api(`${base}/cancel`, "POST");
              setStatus(null);
              setLink("");
            })
          }
        />
      )}
      {step === 2 && status && (
        <form
          className="form login-form"
          onSubmit={(e) => {
            e.preventDefault();
            if (code.length !== 6) return;
            run(async () => {
              setStatus(await api<Status>(`${base}/verify-otp`, "POST", { code }));
            });
          }}
        >
          <h2>{tr("Enter your code")}</h2>
          <p className="connected">
            <CheckCircle2 size={16} /> {tr("Telegram connected")}
            {status.telegram_username ? (
              <>
                {" "}{tr("as")} <strong>@{status.telegram_username}</strong>
              </>
            ) : null}
          </p>
          <p className="auth-lead">{tr("We sent a 6-digit code to your Telegram chat with @")}{status.bot_username}.</p>
          <OtpInput value={code} onChange={setCode} disabled={busy} />
          <CodeTimers status={status} />
          {status.phone_status === "SHARED" && <small className="hint">{tr("📱 Phone number added from Telegram.")}</small>}
          {error && (
            <div className="error" role="alert">
              {tr(error)}
            </div>
          )}
          <button className="primary wide" disabled={busy || !/^\d{6}$/.test(code)}>
            {busy ? tr("Verifying…") : tr("Verify")}
          </button>
          <ResendButton
            status={status}
            busy={busy}
            onResend={() =>
              run(async () => {
                setStatus(await api<Status>(`${base}/resend-otp`, "POST"));
                setCode("");
                setNotice("A new code is on its way. The previous code no longer works.");
              })
            }
          />
          {notice && <p className="login-notice">{tr(notice)}</p>}
        </form>
      )}
      {step === 3 && status && (
        <form
          className="form login-form"
          onSubmit={(e) => {
            e.preventDefault();
            if (passwordProblem(password, confirm, status.username)) return;
            run(async () => {
              await api(`${base}/complete`, "POST", {
                password,
                confirm_password: confirm,
              });
              setPassword("");
              setConfirm("");
              // Signed in: straight to Finora (onboarding or dashboard).
              rememberAuthMode(null);
              resetCsrf();
              await client.invalidateQueries();
            });
          }}
        >
          <h2>{tr("Create your password")}</h2>
          <p className="connected">
            <CheckCircle2 size={16} /> {tr("Telegram verified for username")} <strong>{status.username}</strong>
          </p>
          <NewPasswordFields
            password={password}
            confirm={confirm}
            onPassword={setPassword}
            onConfirm={setConfirm}
            username={status.username}
          />
          {error && (
            <div className="error" role="alert">
              {tr(error)}
            </div>
          )}
          <button className="primary wide" disabled={busy || !!passwordProblem(password, confirm, status.username)}>
            {busy ? tr("Creating…") : kind === "migration" ? tr("Save password") : tr("Create account")}
          </button>
        </form>
      )}
    </>
  );
}

function CodeTimers({ status }: { status: Status }) {
  const left = useCountdown(status.code_expires_at);
  return (
    <small className="hint" aria-live="polite">
      {status.code_expires_at ? (left > 0 ? `${tr("Code expires in")} ${clock(left)}` : tr("This code has expired. Request a new one.")) : ""}
    </small>
  );
}

function ResendButton({ status, busy, onResend }: { status: Status; busy: boolean; onResend: () => void }) {
  const [until] = useState(() => new Date(Date.now() + status.resend_in * 1000).toISOString());
  const wait = useCountdown(status.resend_in > 0 ? until : null);
  return (
    <button type="button" className="text-button" disabled={busy || wait > 0} onClick={onResend}>
      {wait > 0 ? `${tr("Resend code in")} ${wait}${tr("s")}` : tr("Resend code")}
    </button>
  );
}

function TelegramStep({
  status,
  link,
  busy,
  error,
  onRegenerate,
  onResend,
  onCancel,
}: {
  status: Status;
  link: string;
  busy: boolean;
  error: string;
  onRegenerate: () => void;
  onResend: () => void;
  onCancel: () => void;
}) {
  const linkLeft = useCountdown(status.link_expires_at);
  const expired = linkLeft === 0 && !status.awaiting_confirmation && status.status === "TELEGRAM_PENDING";
  const problem = status.problem ? PROBLEMS[status.problem] : "";
  const needsLink = (!link || expired || !!problem) && status.status === "TELEGRAM_PENDING" && !status.awaiting_confirmation;
  const bot = status.bot_username || TELEGRAM_BOT;
  return (
    <div className="telegram-step">
      <div className="telegram-art" aria-hidden>
        <Send size={30} />
      </div>
      <h2>{tr("Connect Telegram")}</h2>
      {status.status === "TELEGRAM_CONNECTED" ? (
        <p className="connected">
          <CheckCircle2 size={16} /> {tr("Telegram connected. Sending your code…")}
        </p>
      ) : status.awaiting_confirmation ? (
        <p className="waiting">
          <Loader2 className="spin" size={16} /> {tr("Tap")} <strong>{tr("Yes, connect")}</strong> {tr("in Telegram to continue.")}
        </p>
      ) : (
        <ol className="telegram-steps">
          <li>
            {tr("Open")} <strong>@{bot}</strong> {tr("in Telegram.")}
          </li>
          <li>
            {tr("Press")} <strong>{tr("Start")}</strong>{tr(", then confirm the connection.")}
          </li>
          <li>{tr("Come back here — this page updates by itself.")}</li>
        </ol>
      )}
      {problem && (
        <div className="error" role="alert">
          <XCircle size={15} /> {problem}
        </div>
      )}
      {link && !needsLink && status.status === "TELEGRAM_PENDING" && !status.awaiting_confirmation && (
        <>
          <a className="telegram wide button" href={link} target="_blank" rel="noreferrer">
            <ExternalLink size={16} /> {tr("Open Telegram")}
          </a>
          <div className="desktop-only">
            <Qr link={link} />
            <small className="hint">{tr("Scan with your phone's camera to open Telegram.")}</small>
          </div>
          <p className="waiting" aria-live="polite">
            <Loader2 className="spin" size={14} /> {tr("Waiting for Telegram… link expires in")} {clock(linkLeft)}
          </p>
        </>
      )}
      {needsLink && (
        <button className="telegram wide" disabled={busy} onClick={onRegenerate}>
          {busy ? tr("Creating link…") : expired || problem ? tr("Create a new link") : tr("Get connection link")}
        </button>
      )}
      {status.problem === "OTP_DELIVERY_FAILED" && (
        <button className="primary wide" disabled={busy} onClick={onResend}>
          {tr("Resend code")}
        </button>
      )}
      {error && (
        <div className="error" role="alert">
          {tr(error)}
        </div>
      )}
      <button type="button" className="text-button" onClick={onCancel} disabled={busy}>
        {tr("Cancel")}
      </button>
    </div>
  );
}
