import { tr } from "../../i18n/core";
import { useState, type FormEvent } from "react";
import { CheckCircle2, Send } from "lucide-react";
import { api } from "../../services/api";
import { FORGOT_KEY, NewPasswordFields, OtpInput, clock, passwordProblem, useCountdown } from "./parts";

type Step = "username" | "code" | "password" | "done";

/**
 * Forgot password: username → 6-digit code in the user's Telegram chat → new password. Answers
 * never reveal whether a username exists; success never signs in. The step survives a reload.
 */
export default function Forgot({ onBack, initialUsername = "" }: { onBack: (username?: string) => void; initialUsername?: string }) {
  const saved = (() => {
    try {
      return JSON.parse(sessionStorage.getItem(FORGOT_KEY) || "null") as { step: Step; username: string } | null;
    } catch {
      return null;
    }
  })();
  const [step, setStepState] = useState<Step>(saved?.step || "username"),
    [username, setUsername] = useState(saved?.username || initialUsername),
    [code, setCode] = useState(""),
    [password, setPassword] = useState(""),
    [confirm, setConfirm] = useState(""),
    [message, setMessage] = useState(""),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [resendAt, setResendAt] = useState<string | null>(null);
  const wait = useCountdown(resendAt);
  const setStep = (next: Step) => {
    if (next === "done") sessionStorage.removeItem(FORGOT_KEY);
    else sessionStorage.setItem(FORGOT_KEY, JSON.stringify({ step: next, username }));
    setStepState(next);
  };
  const back = (name?: string) => {
    sessionStorage.removeItem(FORGOT_KEY);
    onBack(name);
  };

  const run = async (work: () => Promise<void>) => {
    setBusy(true);
    setError("");
    try {
      await work();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  const send = () =>
    run(async () => {
      const r = await api<{ message: string; resend_in: number }>("/auth/forgot-password", "POST", { username });
      setMessage(r.message);
      setResendAt(new Date(Date.now() + r.resend_in * 1000).toISOString());
      setCode("");
      setStep("code");
    });

  return (
    <>
      <h2>
        {step === "done" ? tr("Password changed") : step === "password" ? tr("Choose a new password") : tr("Reset your password")}
      </h2>
      {step === "username" && (
        <form
          className="form login-form"
          onSubmit={(e: FormEvent) => {
            e.preventDefault();
            if (username.trim()) send();
          }}
        >
          <p className="auth-lead">{tr("Enter your Finora username. We'll send a 6-digit code to the Telegram account connected to it.")}</p>
          <label>
            {tr("Username")}
            <input autoComplete="username" autoCapitalize="none" value={username} onChange={(e) => setUsername(e.target.value)} />
          </label>
          {error && <div className="error" role="alert">{tr(error)}</div>}
          <button className="telegram wide" disabled={busy || !username.trim()}>
            <Send size={16} /> {busy ? tr("Sending…") : tr("Send code via Telegram")}
          </button>
        </form>
      )}
      {step === "code" && (
        <form
          className="form login-form"
          onSubmit={(e) => {
            e.preventDefault();
            if (!/^\d{6}$/.test(code)) return;
            run(async () => {
              await api("/auth/reset-password/verify", "POST", { username, code });
              setStep("password");
            });
          }}
        >
          <p className="auth-lead">{tr(message)}</p>
          <OtpInput value={code} onChange={setCode} disabled={busy} />
          {error && <div className="error" role="alert">{tr(error)}</div>}
          <button className="primary wide" disabled={busy || !/^\d{6}$/.test(code)}>
            {busy ? tr("Verifying…") : tr("Verify code")}
          </button>
          <button type="button" className="text-button" disabled={busy || wait > 0} onClick={send}>
            {wait > 0 ? `${tr("Resend code in")} ${clock(wait)}` : tr("Resend code")}
          </button>
        </form>
      )}
      {step === "password" && (
        <form
          className="form login-form"
          onSubmit={(e) => {
            e.preventDefault();
            if (passwordProblem(password, confirm, username)) return;
            run(async () => {
              await api("/auth/reset-password/complete", "POST", { password, confirm_password: confirm });
              setPassword("");
              setConfirm("");
              setStep("done");
            });
          }}
        >
          <p className="connected">
            <CheckCircle2 size={16} /> {tr("Verified. Choose a new password.")}
          </p>
          <NewPasswordFields password={password} confirm={confirm} onPassword={setPassword} onConfirm={setConfirm} username={username} />
          {error && <div className="error" role="alert">{tr(error)}</div>}
          <button className="primary wide" disabled={busy || !!passwordProblem(password, confirm, username)}>
            {busy ? tr("Saving…") : tr("Save new password")}
          </button>
        </form>
      )}
      {step === "done" && (
        <>
          <p className="login-notice">{tr("Your password was changed and every device was signed out. Sign in with your new password.")}</p>
          <button className="primary wide" onClick={() => back(username)}>
            {tr("Back to sign in")}
          </button>
        </>
      )}
      {step !== "done" && (
        <button type="button" className="text-button" onClick={() => back()}>
          {tr("Back to sign in")}
        </button>
      )}
    </>
  );
}
