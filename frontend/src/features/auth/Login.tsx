import { tr } from "../../i18n/core";
import { useEffect, useState, type FormEvent } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { Eye, EyeOff, Lock } from "lucide-react";
import { api, resetCsrf, SIGNED_OUT_REASON } from "../../services/api";
import { AUTH_MODE_KEY, AuthShell, OtpInput, rememberAuthMode } from "./parts";
import Register from "./Register";
import Forgot from "./Forgot";

type Mode = "login" | "register" | "forgot" | "admin-code";

/** Finora sign-in: username and password; create an account or recover through Telegram. */
export default function Login() {
  const client = useQueryClient();
  const [mode, setModeState] = useState<Mode>(() => {
    const saved = sessionStorage.getItem(AUTH_MODE_KEY);
    if (saved === "register" || saved === "forgot") return saved;
    return location.pathname === "/register" || new URLSearchParams(location.search).has("register") ? "register" : "login";
  });
  const setMode = (m: Mode) => {
    rememberAuthMode(m);
    setModeState(m);
  };
  // A sign-up in progress in this browser (HttpOnly cookie) resumes even if the tab was reloaded.
  useEffect(() => {
    if (mode !== "login") return;
    let live = true;
    api<{ status: string }>("/auth/register/status")
      .then((r) => {
        if (live && !["COMPLETED", "EXPIRED", "CANCELLED"].includes(r.status)) setMode("register");
      })
      .catch(() => undefined);
    return () => {
      live = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  const [username, setUsername] = useState(""),
    [password, setPassword] = useState(""),
    [show, setShow] = useState(false),
    [remember, setRemember] = useState(true),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [notice, setNotice] = useState("");
  const [signedOut] = useState(() => {
    const reason = sessionStorage.getItem(SIGNED_OUT_REASON);
    sessionStorage.removeItem(SIGNED_OUT_REASON);
    return reason;
  });

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!username.trim() || !password) return;
    setBusy(true);
    setError("");
    try {
      const r = await api<{ admin_otp_required?: boolean }>("/auth/login", "POST", { username: username.trim(), password, remember });
      setPassword("");
      if (r?.admin_otp_required) {
        // Administrator: no session yet; the code in Telegram completes the sign-in.
        setModeState("admin-code");
        return;
      }
      rememberAuthMode(null);
      resetCsrf();
      await client.invalidateQueries();
    } catch (ex) {
      setError((ex as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <AuthShell>
      {mode === "register" && <Register onExit={() => setMode("login")} />}
      {mode === "admin-code" && <AdminCode onBack={() => setMode("login")} />}
      {mode === "forgot" && (
        <Forgot
          initialUsername={username}
          onBack={(name) => {
            if (name) {
              setUsername(name);
              setNotice("Password changed. Sign in with your new password.");
            }
            setMode("login");
          }}
        />
      )}
      {mode === "login" && (
        <>
          <img className="login-icon" src="/brand/icon.svg" alt="" />
          <h2>{tr("Welcome back")}</h2>
          <p className="auth-lead">{tr("Sign in with your Finora username and password.")}</p>
          {signedOut && (
            <div className="error" role="alert">
              {tr(signedOut)}
            </div>
          )}
          {notice && <p className="login-notice">{tr(notice)}</p>}
          <form className="form login-form" onSubmit={submit}>
            <label>
              {tr("Username")}
              <input
                required
                autoComplete="username"
                autoCapitalize="none"
                spellCheck={false}
                value={username}
                onChange={(e) => setUsername(e.target.value)}
              />
            </label>
            <label>
              {tr("Password")}
              <span className="password-field">
                <input
                  required
                  type={show ? "text" : "password"}
                  autoComplete="current-password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
                <button
                  type="button"
                  className="icon-button"
                  aria-label={show ? tr("Hide password") : tr("Show password")}
                  onClick={() => setShow(!show)}
                >
                  {show ? <EyeOff size={16} /> : <Eye size={16} />}
                </button>
              </span>
            </label>
            <div className="login-row">
              <label className="check">
                <input type="checkbox" checked={remember} onChange={(e) => setRemember(e.target.checked)} />
                {tr("Keep me signed in")}
              </label>
              <button type="button" className="text-button" onClick={() => setMode("forgot")}>
                {tr("Forgot password?")}
              </button>
            </div>
            {error && (
              <div className="error" role="alert">
                {tr(error)}
              </div>
            )}
            <button className="primary wide" disabled={busy || !username.trim() || !password}>
              <Lock size={15} /> {busy ? tr("Signing in…") : tr("Sign in")}
            </button>
          </form>
          <p className="login-links">
            {tr("New to Finora?")}{" "}
            <button className="text-button" onClick={() => setMode("register")}>
              {tr("Create an account")}
            </button>
          </p>
        </>
      )}
    </AuthShell>
  );
}

/** Administrator sign-in, step two: the 6-digit code sent to the administrator's Telegram. */
function AdminCode({ onBack }: { onBack: () => void }) {
  const client = useQueryClient();
  const [code, setCode] = useState(""),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [notice, setNotice] = useState("");
  return (
    <form
      className="form login-form"
      onSubmit={async (e) => {
        e.preventDefault();
        if (!/^\d{6}$/.test(code)) return;
        setBusy(true);
        setError("");
        try {
          await api("/auth/admin/verify", "POST", { code });
          rememberAuthMode(null);
          resetCsrf();
          await client.invalidateQueries();
        } catch (ex) {
          setError((ex as Error).message);
        } finally {
          setBusy(false);
        }
      }}
    >
      <h2>{tr("Administrator verification")}</h2>
      <p className="auth-lead">{tr("Enter the 6-digit code we sent to your Telegram. The console opens only after this step.")}</p>
      <OtpInput value={code} onChange={setCode} disabled={busy} />
      {error && <div className="error" role="alert">{tr(error)}</div>}
      {notice && <p className="login-notice">{tr(notice)}</p>}
      <button className="primary wide" disabled={busy || !/^\d{6}$/.test(code)}>
        {busy ? tr("Verifying…") : tr("Verify and continue")}
      </button>
      <button
        type="button"
        className="text-button"
        disabled={busy}
        onClick={async () => {
          setError("");
          try {
            await api("/auth/admin/resend", "POST");
            setNotice("A new code is on its way.");
          } catch (ex) {
            setError((ex as Error).message);
          }
        }}
      >
        {tr("Resend code")}
      </button>
      <button type="button" className="text-button" onClick={onBack}>
        {tr("Back to sign in")}
      </button>
    </form>
  );
}
