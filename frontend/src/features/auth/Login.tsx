import { useEffect, useState, type FormEvent } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { Eye, EyeOff, Lock } from "lucide-react";
import { api, resetCsrf, SIGNED_OUT_REASON } from "../../services/api";
import { AUTH_MODE_KEY, AuthShell, rememberAuthMode } from "./parts";
import Register from "./Register";
import Forgot from "./Forgot";

type Mode = "login" | "register" | "forgot";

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
      await api("/auth/login", "POST", { username: username.trim(), password, remember });
      setPassword("");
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
          <h2>Welcome back</h2>
          <p className="auth-lead">Sign in with your Finora username and password.</p>
          {signedOut && (
            <div className="error" role="alert">
              {signedOut}
            </div>
          )}
          {notice && <p className="login-notice">{notice}</p>}
          <form className="form login-form" onSubmit={submit}>
            <label>
              Username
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
              Password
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
                  aria-label={show ? "Hide password" : "Show password"}
                  onClick={() => setShow(!show)}
                >
                  {show ? <EyeOff size={16} /> : <Eye size={16} />}
                </button>
              </span>
            </label>
            <div className="login-row">
              <label className="check">
                <input type="checkbox" checked={remember} onChange={(e) => setRemember(e.target.checked)} />
                Keep me signed in
              </label>
              <button type="button" className="text-button" onClick={() => setMode("forgot")}>
                Forgot password?
              </button>
            </div>
            {error && (
              <div className="error" role="alert">
                {error}
              </div>
            )}
            <button className="primary wide" disabled={busy || !username.trim() || !password}>
              <Lock size={15} /> {busy ? "Signing in…" : "Sign in"}
            </button>
          </form>
          <p className="login-links">
            New to Finora?{" "}
            <button className="text-button" onClick={() => setMode("register")}>
              Create an account
            </button>
          </p>
        </>
      )}
    </AuthShell>
  );
}
