import { useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { useQueryClient } from "@tanstack/react-query";
import { ShieldCheck, Layers3, ArrowLeft, MailCheck } from "lucide-react";
import { Brand, ThemeSwitch } from "../../components/glass/System";
import {
  api,
  resetCsrf,
  useData,
  SIGNED_OUT_REASON,
} from "../../services/api";
type Mode = "login" | "register" | "reset" | "sent";
export default function Login() {
  const options = useData<{ google: boolean; email: boolean }>("/auth/options");
  const client = useQueryClient();
  const [mode, setMode] = useState<Mode>("login"),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [notice, setNotice] = useState(""),
    [form, setForm] = useState({
      identifier: "",
      password: "",
      full_name: "",
      username: "",
      email: "",
    }),
    [remember, setRemember] = useState(true);
  const status = new URLSearchParams(location.search).get("auth");
  const [signedOut] = useState(() => {
    const reason = sessionStorage.getItem(SIGNED_OUT_REASON);
    sessionStorage.removeItem(SIGNED_OUT_REASON);
    return reason;
  });
  const set = (k: keyof typeof form) => (e: { target: { value: string } }) =>
    setForm({ ...form, [k]: e.target.value });
  const go = (m: Mode) => {
    setMode(m);
    setError("");
  };
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError("");
    try {
      if (mode === "login") {
        await api("/auth/login", "POST", {
          identifier: form.identifier,
          password: form.password,
          remember,
        });
        resetCsrf();
        await client.invalidateQueries();
        return;
      }
      if (mode === "register") {
        const r = await api<{ message: string }>("/auth/register", "POST", {
          full_name: form.full_name,
          username: form.username,
          email: form.email,
        });
        setForm({ ...form, identifier: form.username, password: "" });
        setNotice(
          r.message +
            " Sign in with your username and that password, then choose your own.",
        );
      } else {
        const r = await api<{ message: string }>(
          "/auth/password-reset",
          "POST",
          { email: form.email },
        );
        setNotice(r.message);
      }
      setMode("sent");
    } catch (ex) {
      setError((ex as Error).message);
    } finally {
      setBusy(false);
    }
  };
  const title = {
    login: "Welcome to Finora",
    register: "Create your account",
    reset: "Reset your password",
    sent: "Check your email",
  }[mode];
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
          <img className="login-icon" src="/brand/icon.svg" alt="" />
          <h2>{title}</h2>
          {mode === "sent" ? (
            <>
              <p className="login-notice">
                <MailCheck size={18} /> {notice}
              </p>
              <button className="primary wide" onClick={() => go("login")}>
                Go to sign in
              </button>
            </>
          ) : (
            <>
              <p>
                {mode === "login"
                  ? "Sign in with your username or email."
                  : mode === "register"
                    ? "We'll email you a one-time password for your first sign-in."
                    : "We'll email a one-time password. Your current password keeps working."}
              </p>
              {signedOut && mode === "login" && (
                <div className="error" role="alert">
                  {signedOut}
                </div>
              )}
              {status && !signedOut && mode === "login" && (
                <div className="error" role="alert">
                  {status === "denied"
                    ? "Sign-in was declined. Use an authorized account."
                    : "Your session expired. Sign in again."}
                </div>
              )}
              {mode === "register" && options.data && !options.data.email && (
                <div className="error" role="alert">
                  Email delivery isn't configured on this server yet, so new
                  accounts can't receive a one-time password.
                </div>
              )}
              <form className="form login-form" onSubmit={submit}>
                {mode === "login" && (
                  <>
                    <label>
                      Username or email
                      <input
                        required
                        autoComplete="username"
                        value={form.identifier}
                        onChange={set("identifier")}
                      />
                    </label>
                    <label>
                      Password
                      <input
                        required
                        type="password"
                        autoComplete="current-password"
                        value={form.password}
                        onChange={set("password")}
                      />
                    </label>
                    <label className="check">
                      <input
                        type="checkbox"
                        checked={remember}
                        onChange={(e) => setRemember(e.target.checked)}
                      />{" "}
                      Keep me signed in for 30 days
                    </label>
                  </>
                )}
                {mode === "register" && (
                  <>
                    <label>
                      Full name
                      <input
                        required
                        maxLength={160}
                        autoComplete="name"
                        value={form.full_name}
                        onChange={set("full_name")}
                      />
                    </label>
                    <label>
                      Username
                      <input
                        required
                        minLength={3}
                        maxLength={40}
                        pattern="[A-Za-z0-9._\-]{3,40}"
                        title="3–40 letters, numbers, dots, dashes or underscores"
                        autoComplete="username"
                        value={form.username}
                        onChange={set("username")}
                      />
                    </label>
                  </>
                )}
                {(mode === "register" || mode === "reset") && (
                  <label>
                    Email
                    <input
                      required
                      type="email"
                      autoComplete="email"
                      value={form.email}
                      onChange={set("email")}
                    />
                  </label>
                )}
                {error && (
                  <div className="error" role="alert">
                    {error}
                  </div>
                )}
                <button className="primary wide" disabled={busy}>
                  {busy
                    ? "Please wait…"
                    : mode === "login"
                      ? "Sign in"
                      : mode === "register"
                        ? "Create account"
                        : "Email me a one-time password"}
                </button>
              </form>
              {mode === "login" ? (
                <div className="login-links">
                  <button className="text-button" onClick={() => go("reset")}>
                    Forgot password?
                  </button>
                  <button
                    className="text-button"
                    onClick={() => go("register")}
                  >
                    Create account
                  </button>
                </div>
              ) : (
                <button className="text-button" onClick={() => go("login")}>
                  <ArrowLeft size={15} /> Back to sign in
                </button>
              )}
              {mode === "login" && options.data?.google && (
                <a className="google" href="/oauth2/authorization/google">
                  <img src="/brand/google-g.png" alt="" />
                  Continue with Google
                </a>
              )}
            </>
          )}
          <Link to="/demo" className="demo-link">
            <Layers3 size={16} /> Explore demo
          </Link>
          <div className="login-security">
            <ShieldCheck size={16} /> Private and secure by design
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
