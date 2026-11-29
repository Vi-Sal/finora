import { useState, type FormEvent } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { KeyRound, LogOut } from "lucide-react";
import { api, resetCsrf } from "../../services/api";
import { Brand } from "../../components/glass/System";
import { useUI } from "../../stores/ui";

/** Password rules shown to the user; the server enforces the same rules. */
export function passwordProblem(next: string, confirm: string, username = "") {
  if (next.length < 10 || next.length > 64) return "Use 10 to 64 characters.";
  if (!/[A-Za-z]/.test(next) || !/\d/.test(next))
    return "Use at least one letter and one number.";
  if (username && next.toLowerCase().includes(username.toLowerCase()))
    return "Don't include your username.";
  if (next !== confirm) return "The new passwords don't match.";
  return "";
}

export function PasswordForm({
  username,
  forced = false,
  onDone,
}: {
  username?: string;
  forced?: boolean;
  onDone?: () => void;
}) {
  const client = useQueryClient();
  const [current, setCurrent] = useState(""),
    [next, setNext] = useState(""),
    [confirm, setConfirm] = useState(""),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const problem = passwordProblem(next, confirm, username);
    if (problem) return setError(problem);
    setBusy(true);
    setError("");
    try {
      // The forced change follows a one-time-password sign-in, so it is not asked for again.
      await api(
        "/auth/change-password",
        "POST",
        forced ? { new_password: next } : { current_password: current, new_password: next },
      );
      resetCsrf();
      useUI.getState().notify("Password updated");
      await client.invalidateQueries();
      onDone?.();
    } catch (ex) {
      setError((ex as Error).message);
    } finally {
      setBusy(false);
    }
  };
  return (
    <form className="form" onSubmit={submit}>
      {!forced && (
        <label>
          Current password
          <input
            required
            type="password"
            autoComplete="current-password"
            value={current}
            onChange={(e) => setCurrent(e.target.value)}
          />
        </label>
      )}
      <label>
        New password
        <input
          required
          type="password"
          autoComplete="new-password"
          value={next}
          onChange={(e) => setNext(e.target.value)}
        />
      </label>
      <label>
        Confirm new password
        <input
          required
          type="password"
          autoComplete="new-password"
          value={confirm}
          onChange={(e) => setConfirm(e.target.value)}
        />
      </label>
      <small>
        10–64 characters with at least one letter and one number. Don't use your
        username.
      </small>
      {error && (
        <div className="error" role="alert">
          {error}
        </div>
      )}
      <button className="primary" disabled={busy}>
        {busy ? "Saving…" : forced ? "Set password and continue" : "Change password"}
      </button>
    </form>
  );
}

export default function ForcedPasswordChange({
  username,
}: {
  username: string;
}) {
  return (
    <main className="onboarding">
      <Brand />
      <section className="card">
        <div className="feature-icon">
          <KeyRound />
        </div>
        <h1>Choose your password</h1>
        <p>
          You signed in with a one-time password. Set your own password to
          continue to Finora.
        </p>
        <PasswordForm username={username} forced />
        <button
          className="text-button"
          onClick={async () => {
            await api("/auth/logout", "POST").catch(() => undefined);
            location.assign("/");
          }}
        >
          <LogOut size={15} /> Sign out
        </button>
      </section>
    </main>
  );
}
