import { useState, type FormEvent } from "react";
import { CheckCircle2, KeyRound, Send } from "lucide-react";
import { api } from "../../services/api";
import { NewPasswordFields, OtpInput, clock, passwordProblem, useCountdown } from "./parts";

type Step = "username" | "code" | "recovery" | "password" | "done";

/**
 * Forgot password: username → 6-digit code in the user's Telegram chat (or a backup recovery
 * code) → new password. Answers never reveal whether a username exists; success never signs in.
 */
export default function Forgot({ onBack, initialUsername = "" }: { onBack: (username?: string) => void; initialUsername?: string }) {
  const [step, setStep] = useState<Step>("username"),
    [username, setUsername] = useState(initialUsername),
    [code, setCode] = useState(""),
    [recovery, setRecovery] = useState(""),
    [password, setPassword] = useState(""),
    [confirm, setConfirm] = useState(""),
    [message, setMessage] = useState(""),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [resendAt, setResendAt] = useState<string | null>(null);
  const wait = useCountdown(resendAt);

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
        {step === "done" ? "Password changed" : step === "password" ? "Choose a new password" : "Reset your password"}
      </h2>
      {step === "username" && (
        <form
          className="form login-form"
          onSubmit={(e: FormEvent) => {
            e.preventDefault();
            if (username.trim()) send();
          }}
        >
          <p className="auth-lead">Enter your Finora username. We'll send a 6-digit code to the Telegram account connected to it.</p>
          <label>
            Username
            <input autoComplete="username" autoCapitalize="none" value={username} onChange={(e) => setUsername(e.target.value)} />
          </label>
          {error && <div className="error" role="alert">{error}</div>}
          <button className="telegram wide" disabled={busy || !username.trim()}>
            <Send size={16} /> {busy ? "Sending…" : "Send code via Telegram"}
          </button>
          <button type="button" className="text-button" onClick={() => setStep("recovery")}>
            <KeyRound size={14} /> Use a recovery code instead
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
          <p className="auth-lead">{message}</p>
          <OtpInput value={code} onChange={setCode} disabled={busy} />
          {error && <div className="error" role="alert">{error}</div>}
          <button className="primary wide" disabled={busy || !/^\d{6}$/.test(code)}>
            {busy ? "Verifying…" : "Verify code"}
          </button>
          <button type="button" className="text-button" disabled={busy || wait > 0} onClick={send}>
            {wait > 0 ? `Resend code in ${clock(wait)}` : "Resend code"}
          </button>
          <button type="button" className="text-button" onClick={() => setStep("recovery")}>
            <KeyRound size={14} /> Use a recovery code instead
          </button>
        </form>
      )}
      {step === "recovery" && (
        <form
          className="form login-form"
          onSubmit={(e) => {
            e.preventDefault();
            run(async () => {
              await api("/auth/recovery-codes/redeem", "POST", { username, recovery_code: recovery });
              setStep("password");
            });
          }}
        >
          <p className="auth-lead">Each backup recovery code works once. Using one signs out every device after you set a new password.</p>
          <label>
            Username
            <input autoComplete="username" autoCapitalize="none" value={username} onChange={(e) => setUsername(e.target.value)} />
          </label>
          <label>
            Recovery code
            <input autoComplete="off" autoCapitalize="none" spellCheck={false} placeholder="xxxxx-xxxxx" value={recovery} onChange={(e) => setRecovery(e.target.value)} />
          </label>
          {error && <div className="error" role="alert">{error}</div>}
          <button className="primary wide" disabled={busy || !username.trim() || recovery.replace(/[\s-]/g, "").length !== 10}>
            {busy ? "Checking…" : "Continue"}
          </button>
          <button type="button" className="text-button" onClick={() => setStep("username")}>
            Send a code via Telegram instead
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
            <CheckCircle2 size={16} /> Verified. Choose a new password.
          </p>
          <NewPasswordFields password={password} confirm={confirm} onPassword={setPassword} onConfirm={setConfirm} username={username} />
          {error && <div className="error" role="alert">{error}</div>}
          <button className="primary wide" disabled={busy || !!passwordProblem(password, confirm, username)}>
            {busy ? "Saving…" : "Save new password"}
          </button>
        </form>
      )}
      {step === "done" && (
        <>
          <p className="login-notice">Your password was changed and every device was signed out. Sign in with your new password.</p>
          <button className="primary wide" onClick={() => onBack(username)}>
            Back to sign in
          </button>
        </>
      )}
      {step !== "done" && (
        <button type="button" className="text-button" onClick={() => onBack()}>
          Back to sign in
        </button>
      )}
    </>
  );
}
